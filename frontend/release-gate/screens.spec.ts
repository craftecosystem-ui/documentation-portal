import { test } from "./gate";
import { everyScreen, firstOf, listFlows, listOf, type Flow, type Params, type Portal, type Read, type Resolvers, type Switch } from "./screens";

const first =
  (path: string, key = "id", field = "id") =>
  async (read: Read): Promise<Params | null> => {
    const value = firstOf(await read(path), field);
    return value ? { [key]: value } : null;
  };

const RESOLVERS: Resolvers = {
  "/digest/[id]": async (read) => {
    const link = listOf(await read("/api/notifications?limit=100"))
      .map((item) => String(item.link ?? ""))
      .find((path) => /^\/digest\/[^/?#]+/.test(path));
    return link ? { id: decodeURIComponent(link.split("/")[2].split(/[?#]/)[0]) } : null;
  },
  "/remote/[type]/[id]": async (read) => {
    for (const word of ["craft", "artisan", "weaving"]) {
      const body = (await read(`/api/search/unified?q=${word}&scope=all&limit=5&page=1`)) as {
        groups?: { items?: { local?: boolean; href?: string }[] }[];
      };
      const hit = (body.groups ?? []).flatMap((group) => group.items ?? []).find((item) => item.local === false && item.href?.startsWith("/remote/"));
      if (hit?.href) {
        const [, , type, id] = hit.href.split(/[?#]/)[0].split("/");
        return { type: decodeURIComponent(type), id: decodeURIComponent(id) };
      }
    }
    return null;
  },
  "/artisans/[id]": first("/api/artisans?page=1&pageSize=1"),
  "/products/[id]": first("/api/products?page=1&pageSize=1"),
  "/tools/[id]": first("/api/tools?page=1&pageSize=1"),
  "/processes/[id]": first("/api/processes?page=1&pageSize=1"),
  "/crafts/[id]": first("/api/crafts?page=1&pageSize=1"),
  "/workshops/[id]": first("/api/workshops?page=1&pageSize=1"),
  "/media/[id]": first("/api/media?page=1&pageSize=1"),
  "/transcribe-recordings/[id]": first("/api/transcribe-recordings?show=all&page=1&pageSize=1"),
  "/data/go/open/[kind]/[id]": async (read) => {
    const id = firstOf(await read("/api/artisans?page=1&pageSize=1"));
    return id ? { kind: "artisan", id } : null;
  },
  "/data/go/media/[id]/download": async (read) => {
    for (const item of listOf(await read("/api/media?page=1&pageSize=5"))) {
      const id = String(item.id ?? "");
      if (!id) continue;
      const ready = await read(`/api/data/go/media/${encodeURIComponent(id)}/download?as=json`).then(
        () => true,
        () => false
      );
      if (ready) return { id };
    }
    return null;
  },
  "/data/go/transcript/[id]/[format]": async (read) => {
    const id = firstOf(await read("/api/data/transcripts?limit=1"), "mediaId");
    if (!id) return null;
    await read(`/api/data/go/transcript/${encodeURIComponent(id)}/docx`);
    return { id, format: "docx" };
  },
  "/data/report-schedules/[id]": async (read) => {
    const sent = listOf(await read("/api/data/report/schedules")).find((item) => item.lastFile);
    return sent ? { id: String(sent.id) } : null;
  },
  "/questionnaires/[id]": first("/api/questionnaires?page=1&pageSize=1"),
  "/questionnaire/sessions/[id]": async (read) => {
    const me = (await read("/api/auth/me")) as { id?: string };
    const free = listOf(await read("/api/questionnaire/sessions?limit=50")).find(
      (item) => !(Array.isArray(item.researchers) ? item.researchers : []).some((r) => (r as { userId?: string }).userId === me.id)
    );
    return free ? { id: String(free.id) } : null;
  },
  "/questionnaire/consolidated/[artisanId]": first("/api/artisans?page=1&pageSize=1", "artisanId"),
  "/users/[id]": first("/api/users?page=1&pageSize=1"),
  "/ask/[id]": first("/api/archive/answers?limit=1"),
  "/themes/[id]": first("/api/themes/codebooks")
};

RESOLVERS["/questionnaire/interviews/[id]"] = RESOLVERS["/questionnaire/sessions/[id]"];
RESOLVERS["/questionnaire/workbooks/[id]"] = RESOLVERS["/questionnaires/[id]"];

const NOT_OPENED: Record<string, string> = {
  "/report-share/[token]": "every open of a shared report adds a view its owner sees"
};

const ARCHIVE: Switch = {
  name: "archive",
  on: (read) =>
    read("/api/archive/answers?limit=1").then(
      () => true,
      (error: unknown) => !String(error).includes("answered 404")
    )
};

const SWITCHES: Record<string, Switch> = {
  "/ask": ARCHIVE,
  "/ask/[id]": ARCHIVE
};

const FLOWS: Flow[] = [
  { list: "/artisans", record: "/artisans/[id]" },
  { list: "/products", record: "/products/[id]" },
  { list: "/tools", record: "/tools/[id]" },
  { list: "/processes", record: "/processes/[id]" },
  { list: "/crafts", record: "/crafts/[id]" },
  { list: "/workshops", record: "/workshops/[id]" },
  { list: "/questionnaires", record: "/questionnaires/[id]" }
];

const PORTAL: Portal = { resolvers: RESOLVERS, flows: FLOWS, notOpened: NOT_OPENED, switches: SWITCHES };

test.use({ trace: "off" });

test("every screen at four widths", async ({ page, gate }) => {
  test.setTimeout(100 * 60_000);
  await everyScreen(page, gate, PORTAL);
});

test("a record opened from its list survives back, forward, reload and a deep link", async ({ page, gate }) => {
  test.setTimeout(30 * 60_000);
  await listFlows(page, gate, PORTAL);
});
