export const ARCHIVE_MAX_ENTRIES = 2_000;
export const ARCHIVE_MAX_BYTES = 20 * 1024 * 1024 * 1024;
const LIBRARY_MAX_BYTES = 1024 * 1024 * 1024;
const MAX_RATIO = 200;
const BLOCK = 512;

export type ArchiveEntry = { name: string; size: number; open: () => Promise<Blob>; refused?: string };
export type ArchiveKind = "zip" | "tar" | "tgz" | "7z" | "rar";

export class ArchiveProblem extends Error {}

const DAMAGED = "This archive is damaged or unfinished. Ask for it again, or unpack it and add the files.";
const LOCKED = "This archive has a password. Unpack it on your device, then add the files.";
const NO_NAMES = "No file names can be read here. The archive is empty, or has a password that hides them.";
const TOO_MANY = `This archive holds more than ${ARCHIVE_MAX_ENTRIES.toLocaleString("en-IN")} files. Split it into smaller ones.`;
const TOO_LARGE = "This archive is too large once unpacked. Split it into smaller ones.";

export function archiveKind(name: string): ArchiveKind | null {
  const match = /\.(zip|tar|tar\.gz|tgz|7z|rar)$/i.exec(name);
  if (!match) return null;
  const ending = match[1].toLowerCase();
  return ending === "tar.gz" ? "tgz" : (ending as ArchiveKind);
}

export function plainName(path: string): string {
  const last = path.replace(/\\/g, "/").split("/").filter((part) => part && part !== "." && part !== "..").pop() ?? "";
  return last.replace(/[\u0000-\u001f\u007f\u202a-\u202e\u2066-\u2069]/g, "").trim();
}

function hidden(path: string): boolean {
  const name = plainName(path);
  return !name || name.startsWith("._") || name === ".DS_Store" || name === "Thumbs.db" || /(^|\/)__MACOSX\//.test(path);
}

class Limits {
  private entries = 0;
  private bytes = 0;

  add(size: number): void {
    this.entries += 1;
    this.bytes += size;
    if (this.entries > ARCHIVE_MAX_ENTRIES) throw new ArchiveProblem(TOO_MANY);
    if (!Number.isFinite(size) || size < 0) throw new ArchiveProblem(DAMAGED);
    if (this.bytes > ARCHIVE_MAX_BYTES) throw new ArchiveProblem(TOO_LARGE);
  }
}

async function view(file: Blob, start: number, end: number): Promise<DataView> {
  return new DataView(await file.slice(start, end).arrayBuffer());
}

async function exactly(stream: ReadableStream<Uint8Array<ArrayBuffer>>, size: number): Promise<Blob> {
  let seen = 0;
  const counted = stream.pipeThrough(
    new TransformStream<Uint8Array<ArrayBuffer>, Uint8Array<ArrayBuffer>>({
      transform(chunk, controller) {
        seen += chunk.byteLength;
        if (seen > size) throw new ArchiveProblem(DAMAGED);
        controller.enqueue(chunk);
      }
    })
  );
  const blob = await new Response(counted).blob().catch(() => {
    throw new ArchiveProblem(DAMAGED);
  });
  if (blob.size !== size) throw new ArchiveProblem(DAMAGED);
  return blob;
}

async function listZip(file: Blob): Promise<ArchiveEntry[]> {
  const tailStart = Math.max(0, file.size - 65_557);
  const tail = await view(file, tailStart, file.size);
  let end = tail.byteLength - 22;
  while (end >= 0 && tail.getUint32(end, true) !== 0x06054b50) end -= 1;
  if (end < 0) throw new ArchiveProblem(DAMAGED);
  let count = tail.getUint16(end + 10, true);
  let size = tail.getUint32(end + 12, true);
  let start = tail.getUint32(end + 16, true);
  if (count === 0xffff || size === 0xffffffff || start === 0xffffffff) {
    if (end < 20 || tail.getUint32(end - 20, true) !== 0x07064b50) throw new ArchiveProblem(DAMAGED);
    const at = Number(tail.getBigUint64(end - 12, true));
    const wide = await view(file, at, at + 56);
    if (wide.byteLength < 56 || wide.getUint32(0, true) !== 0x06064b50) throw new ArchiveProblem(DAMAGED);
    count = Number(wide.getBigUint64(32, true));
    size = Number(wide.getBigUint64(40, true));
    start = Number(wide.getBigUint64(48, true));
  }
  if (count > ARCHIVE_MAX_ENTRIES) throw new ArchiveProblem(TOO_MANY);
  if (start + size > file.size) throw new ArchiveProblem(DAMAGED);
  const list = await view(file, start, start + size);
  const limits = new Limits();
  const entries: ArchiveEntry[] = [];
  let at = 0;
  for (let index = 0; index < count; index += 1) {
    if (at + 46 > list.byteLength || list.getUint32(at, true) !== 0x02014b50) throw new ArchiveProblem(DAMAGED);
    const flags = list.getUint16(at + 8, true);
    const method = list.getUint16(at + 10, true);
    let packed = list.getUint32(at + 20, true);
    let unpacked = list.getUint32(at + 24, true);
    const nameLength = list.getUint16(at + 28, true);
    const extraLength = list.getUint16(at + 30, true);
    const commentLength = list.getUint16(at + 32, true);
    let header = list.getUint32(at + 42, true);
    const nameEnd = at + 46 + nameLength;
    if (nameEnd + extraLength > list.byteLength) throw new ArchiveProblem(DAMAGED);
    const name = new TextDecoder(flags & 0x800 ? "utf-8" : "ibm866").decode(new Uint8Array(list.buffer, at + 46, nameLength));
    for (let extra = nameEnd; extra + 4 <= nameEnd + extraLength; ) {
      const id = list.getUint16(extra, true);
      const length = list.getUint16(extra + 2, true);
      if (id === 1) {
        let field = extra + 4;
        const next = () => {
          if (field + 8 > extra + 4 + length) throw new ArchiveProblem(DAMAGED);
          const value = Number(list.getBigUint64(field, true));
          field += 8;
          return value;
        };
        if (unpacked === 0xffffffff) unpacked = next();
        if (packed === 0xffffffff) packed = next();
        if (header === 0xffffffff) header = next();
      }
      extra += 4 + length;
    }
    at = nameEnd + extraLength + commentLength;
    if (name.endsWith("/") || hidden(name)) continue;
    limits.add(unpacked);
    if (flags & 1) throw new ArchiveProblem(LOCKED);
    if (unpacked > 1024 * 1024 && unpacked > packed * MAX_RATIO) throw new ArchiveProblem(TOO_LARGE);
    entries.push({
      name: plainName(name),
      size: unpacked,
      open: async () => {
        const local = await view(file, header, header + 30);
        if (local.byteLength < 30 || local.getUint32(0, true) !== 0x04034b50) throw new ArchiveProblem(DAMAGED);
        const from = header + 30 + local.getUint16(26, true) + local.getUint16(28, true);
        const body = file.slice(from, from + packed);
        if (method === 0) return body;
        if (method !== 8) throw new ArchiveProblem("This archive is packed in a way this page can't read. Unpack it on your device, then add the files.");
        return exactly(body.stream().pipeThrough(new DecompressionStream("deflate-raw")), unpacked);
      }
    });
  }
  return entries;
}

function octal(bytes: Uint8Array): number {
  if (bytes[0] & 0x80) return bytes.slice(1).reduce((value, byte) => value * 256 + byte, 0);
  return parseInt(text(bytes).trim() || "0", 8);
}

function text(bytes: Uint8Array): string {
  const end = bytes.indexOf(0);
  return new TextDecoder().decode(end < 0 ? bytes : bytes.subarray(0, end));
}

async function listTar(file: Blob): Promise<ArchiveEntry[]> {
  const limits = new Limits();
  const entries: ArchiveEntry[] = [];
  let longName = "";
  let longSize: number | null = null;
  for (let at = 0; at + BLOCK <= file.size; ) {
    const head = new Uint8Array(await file.slice(at, at + BLOCK).arrayBuffer());
    if (head.every((byte) => byte === 0)) break;
    const sum = head.reduce((total, byte, index) => total + (index >= 148 && index < 156 ? 32 : byte), 0);
    if (octal(head.subarray(148, 156)) !== sum) throw new ArchiveProblem(DAMAGED);
    const type = String.fromCharCode(head[156] || 48);
    const size: number = type === "x" || type === "L" ? octal(head.subarray(124, 136)) : (longSize ?? octal(head.subarray(124, 136)));
    const body = at + BLOCK;
    if (!Number.isFinite(size) || body + size > file.size) throw new ArchiveProblem(DAMAGED);
    at = body + Math.ceil(size / BLOCK) * BLOCK;
    if (type === "L" || type === "x") {
      if (size > 64 * 1024) throw new ArchiveProblem(DAMAGED);
      const extra: string = await file.slice(body, body + size).text();
      if (type === "L") longName = extra.replace(/\0+$/, "");
      else {
        longName = /(?:^|\n)\d+ path=([^\n]*)/.exec(extra)?.[1] ?? longName;
        const wide: string | undefined = /(?:^|\n)\d+ size=(\d+)/.exec(extra)?.[1];
        longSize = wide ? Number(wide) : longSize;
      }
      continue;
    }
    const folder = text(head.subarray(345, 500));
    const name = longName || (folder ? `${folder}/` : "") + text(head.subarray(0, 100));
    longName = "";
    longSize = null;
    if (type !== "0" || hidden(name)) continue;
    limits.add(size);
    entries.push({ name: plainName(name), size, open: async () => file.slice(body, body + size) });
  }
  if (!entries.length && file.size < BLOCK) throw new ArchiveProblem(DAMAGED);
  return entries;
}

async function gunzip(file: Blob): Promise<Blob> {
  const room = Math.min(ARCHIVE_MAX_BYTES, Math.max(64 * 1024 * 1024, file.size * MAX_RATIO));
  let seen = 0;
  let swollen = false;
  const counted = file
    .stream()
    .pipeThrough(new DecompressionStream("gzip"))
    .pipeThrough(
      new TransformStream<Uint8Array<ArrayBuffer>, Uint8Array<ArrayBuffer>>({
        transform(chunk, controller) {
          seen += chunk.byteLength;
          swollen = seen > room;
          if (swollen) throw new ArchiveProblem(TOO_LARGE);
          controller.enqueue(chunk);
        }
      })
    );
  return new Response(counted).blob().catch(() => {
    throw new ArchiveProblem(swollen ? TOO_LARGE : DAMAGED);
  });
}

function rarLocked(bytes: Uint8Array): boolean {
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  const is = (...sign: number[]) => sign.every((value, at) => bytes[at] === value);
  if (is(0x52, 0x61, 0x72, 0x21, 0x1a, 0x07, 0x00)) {
    for (let at = 7; at + 11 <= bytes.length; ) {
      const type = bytes[at + 2], flags = view.getUint16(at + 3, true), size = view.getUint16(at + 5, true);
      if (type === 0x73 && flags & 0x80) return true;
      if (type === 0x74) return (flags & 0x04) !== 0;
      if (size < 7) return false;
      at += size + (flags & 0x8000 ? view.getUint32(at + 7, true) : 0);
    }
    return false;
  }
  if (!is(0x52, 0x61, 0x72, 0x21, 0x1a, 0x07, 0x01, 0x00)) return false;
  let at = 8;
  const number = () => {
    let value = 0;
    for (let scale = 1; at < bytes.length; scale *= 128) {
      const byte = bytes[at++];
      value += (byte & 127) * scale;
      if (byte < 128) break;
    }
    return value;
  };
  while (at + 7 < bytes.length) {
    at += 4;
    const length = number(), end = at + length, type = number(), flags = number();
    if (type === 4) return true;
    const extra = flags & 1 ? number() : 0, data = flags & 2 ? number() : 0;
    if (type === 2) {
      for (at = end - extra; at < end; ) {
        const size = number(), next = at + size;
        if (number() === 1) return true;
        if (!size) break;
        at = next;
      }
      return false;
    }
    if (!length) return false;
    at = end + data;
  }
  return false;
}

const openArchives = new Set<{ close: () => Promise<void> }>();

export function closeArchives(): void {
  for (const archive of openArchives) void archive.close().catch(() => undefined);
  openArchives.clear();
}

async function listWithLibrary(file: File): Promise<ArchiveEntry[]> {
  if (file.size > LIBRARY_MAX_BYTES) throw new ArchiveProblem("A 7Z or RAR archive can be at most 1 GB here. Unpack it on your device, then add the files.");
  if (rarLocked(new Uint8Array(await file.slice(0, 64 * 1024).arrayBuffer()))) throw new ArchiveProblem(LOCKED);
  const { Archive } = await import("libarchive.js");
  Archive.init({ workerUrl: process.env.NEXT_PUBLIC_ARCHIVE_WORKER });
  const archive = await Archive.open(file).catch(() => {
    throw new ArchiveProblem(DAMAGED);
  });
  openArchives.add(archive);
  if (await archive.hasEncryptedData().catch(() => false)) throw new ArchiveProblem(LOCKED);
  const files = await archive.getFilesArray().catch(() => {
    throw new ArchiveProblem(DAMAGED);
  });
  if (!files.length) throw new ArchiveProblem(NO_NAMES);
  const limits = new Limits();
  const entries: ArchiveEntry[] = [];
  for (const { file: packed, path } of files) {
    if (hidden(`${path}${packed.name}`)) continue;
    limits.add(packed.size);
    entries.push({
      name: plainName(packed.name),
      size: packed.size,
      refused: packed.size > LIBRARY_MAX_BYTES ? "Larger than 1 GB inside a 7Z or RAR archive. Unpack it on your device, then add it." : undefined,
      open: () =>
        packed.extract().catch((error: unknown) => {
          throw new ArchiveProblem(/encrypt|passw|passphrase|crypt/i.test(String(error)) ? LOCKED : DAMAGED);
        })
    });
  }
  return entries;
}

export async function listArchive(file: File): Promise<ArchiveEntry[]> {
  const kind = archiveKind(file.name);
  if (kind === "zip") return listZip(file);
  if (kind === "tar") return listTar(file);
  if (kind === "tgz") return listTar(await gunzip(file));
  return listWithLibrary(file);
}
