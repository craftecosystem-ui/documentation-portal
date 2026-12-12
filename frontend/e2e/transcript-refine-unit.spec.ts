import { expect, test } from "@playwright/test";

import {
  mayRefine
} from "@/lib/transcriptRefine";
import type { MediaFile, User } from "@/lib/types";

const media = (patch: Partial<MediaFile> & { uploadedById?: string | null } = {}) =>
  ({ id: "m1", mediaType: "AUDIO", transcriptText: "Speaker 1: namaste", uploadedById: "u1", ...patch }) as unknown as MediaFile;

const user = (id: string, role: string) => ({ id, role }) as unknown as User;

test("@qf:R1 the uploader and content admins may refine a stored transcript, nobody else", () => {
  expect(mayRefine(user("u1", "RESEARCHER"), media())).toBe(true);
  expect(mayRefine(user("u2", "ADMIN"), media())).toBe(true);
  expect(mayRefine(user("u2", "MINISTRY_ADMIN"), media())).toBe(true);
  expect(mayRefine(user("u2", "RESEARCHER"), media())).toBe(false);
  expect(mayRefine(null, media())).toBe(false);
  expect(mayRefine(user("u1", "RESEARCHER"), media({ transcriptText: "  " }))).toBe(false);
  expect(mayRefine(user("u3", "RESEARCHER"), media({ uploadedById: null, uploadedBy: { id: "u3" } as User }))).toBe(true);
});
