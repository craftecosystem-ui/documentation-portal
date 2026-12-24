import { expect, test } from "@playwright/test";
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";

import { Markdown } from "@/components/Markdown";

const render = (text: string) => renderToStaticMarkup(createElement(Markdown, { text }));

test.describe("Stored Markdown never loads a remote image by itself", () => {
  test("an https image and a reference-style image are not fetched either", () => {
    expect(render("![x](https://evil.invalid/a.gif)")).not.toContain("<img");
    expect(render("![y][ref]\n\n[ref]: https://evil.invalid/b.gif")).not.toContain("<img");
  });
});
