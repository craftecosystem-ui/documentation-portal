import anyAscii from "any-ascii";

export function asciiFold(value: string): string {
  return anyAscii(value);
}

export function asciiFoldReady(): boolean {
  return true;
}

export function loadAsciiFold(): Promise<void> {
  return Promise.resolve();
}
