import io
import sys
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import strip_comments as sc


def strip(text, lang, path=""):
    return sc.strip_text(text, lang, path)[0]


def run_cli(*argv):
    out = io.StringIO()
    err = io.StringIO()
    with redirect_stdout(out), redirect_stderr(err):
        code = sc.main(list(argv))
    return code, out.getvalue(), err.getvalue()


class PythonCases(unittest.TestCase):
    def test_comments_docstrings_and_directives(self):
        src = (
            "#!/usr/bin/env python3\n"
            "# -*- coding: utf-8 -*-\n"
            '"""Module docstring."""\n'
            "\n"
            "import os  # noqa: F401\n"
            "URL = 'http://example.com/#anchor'  # trailing\n"
            'HASH = "# not a comment"\n'
            "\n"
            "\n"
            "def only_doc():\n"
            '    """Only a docstring."""\n'
            "\n"
            "\n"
            "class Thing:\n"
            '    """Class doc.\n'
            "\n"
            "    More.\n"
            '    """\n'
            "\n"
            "    value = 1  # type: int\n"
            "\n"
            "    def method(self):\n"
            "        '''Doc.'''\n"
            "        # a comment line\n"
            '        return f"{self.value} # kept"  # prose  # noqa: E501\n'
        )
        want = (
            "#!/usr/bin/env python3\n"
            "# -*- coding: utf-8 -*-\n"
            "import os  # noqa: F401\n"
            "URL = 'http://example.com/#anchor'\n"
            'HASH = "# not a comment"\n'
            "\n"
            "\n"
            "def only_doc():\n"
            "    pass\n"
            "\n"
            "\n"
            "class Thing:\n"
            "    value = 1  # type: int\n"
            "\n"
            "    def method(self):\n"
            '        return f"{self.value} # kept"  # noqa: E501\n'
        )
        self.assertEqual(strip(src, "python"), want)

    def test_pragmas_kept(self):
        src = "x = 1  # pragma: no cover\ny = 2  # pylint: disable=x\n# fmt: off\nz = 3  # ruff: noqa\n# fmt: on\n"
        self.assertEqual(strip(src, "python"), src)

class ScriptCases(unittest.TestCase):
    def test_typescript(self):
        src = (
            '"use client";\n'
            "// leading comment\n"
            'import x from "y"; // trailing\n'
            'const url = "https://example.com//path"; /* block */\n'
            "const re = /\\/\\/[^/]*\\/*/g;\n"
            "const div = a / b / c; // division\n"
            'const tpl = `a ${ `nested ${x /* in expr */}` } // not comment ${"}"} /* nor this */`;\n'
            "// @ts-expect-error -- deliberate\n"
            'const y: number = "s";\n'
            "/* eslint-disable no-console */\n"
            "// eslint-disable-next-line @typescript-eslint/no-explicit-any\n"
            "const z = /*#__PURE__*/ make();\n"
            "/**\n"
            " * JSDoc prose.\n"
            " */\n"
            "export function f() {}\n"
        )
        want = (
            '"use client";\n'
            'import x from "y";\n'
            'const url = "https://example.com//path";\n'
            "const re = /\\/\\/[^/]*\\/*/g;\n"
            "const div = a / b / c;\n"
            'const tpl = `a ${ `nested ${x }` } // not comment ${"}"} /* nor this */`;\n'
            "// @ts-expect-error -- deliberate\n"
            'const y: number = "s";\n'
            "/* eslint-disable no-console */\n"
            "// eslint-disable-next-line @typescript-eslint/no-explicit-any\n"
            "const z = /*#__PURE__*/ make();\n"
            "export function f() {}\n"
        )
        self.assertEqual(strip(src, "ts", "a.ts"), want)

    def test_directives_kept(self):
        src = (
            '/// <reference types="next" />\n'
            "// @ts-nocheck\n"
            "// prettier-ignore\n"
            "/* istanbul ignore next */\n"
            "// biome-ignore lint: reason\n"
            "//noinspection JSUnusedGlobalSymbols\n"
            "const a = import(/* webpackChunkName: \"x\" */ \"./x\");\n"
            "// @ts-ignore\n"
            "'use server';\n"
        )
        self.assertEqual(strip(src, "ts", "a.ts"), src)

    def test_tsx_text_strings_and_jsx_comments(self):
        src = (
            "export function C() {\n"
            "  return (\n"
            "    <div title=\"a // b\" data-x={'/* no */'}>\n"
            "      {/* a JSX comment */}\n"
            "      Don't stop // this is text\n"
            "      {value /* inner */}\n"
            '      <a href="https://x.y/#z">https://link</a>\n'
            "      {/* eslint-disable-next-line */}\n"
            "    </div>\n"
            "  );\n"
            "}\n"
            "const g = <T,>(v: T) => v; // generic arrow\n"
        )
        want = (
            "export function C() {\n"
            "  return (\n"
            "    <div title=\"a // b\" data-x={'/* no */'}>\n"
            "      Don't stop // this is text\n"
            "      {value }\n"
            '      <a href="https://x.y/#z">https://link</a>\n'
            "      {/* eslint-disable-next-line */}\n"
            "    </div>\n"
            "  );\n"
            "}\n"
            "const g = <T,>(v: T) => v;\n"
        )
        self.assertEqual(strip(src, "tsx", "a.tsx"), want)

class JvmCases(unittest.TestCase):
    def test_kotlin(self):
        src = (
            "#!/usr/bin/env kotlin\n"
            "package a.b // trailing\n"
            "\n"
            "/* outer /* nested */ still comment */\n"
            "/** KDoc */\n"
            '@Suppress("UNCHECKED_CAST")\n'
            "fun f(): String {\n"
            '    val url = "http://x.y/*not*/" // c\n'
            '    val raw = """\n'
            "        // inside raw ${'$'}{x}\n"
            '        /* also inside */ ${ g("/* q */") /* real */ }\n'
            '    """\n'
            "    val ch = '\"' // quote char\n"
            '    val t = "a ${b /* c */} d" //noinspection SpellCheckingInspection\n'
            "    return url\n"
            "}\n"
        )
        want = (
            "#!/usr/bin/env kotlin\n"
            "package a.b\n"
            "\n"
            '@Suppress("UNCHECKED_CAST")\n'
            "fun f(): String {\n"
            '    val url = "http://x.y/*not*/"\n'
            '    val raw = """\n'
            "        // inside raw ${'$'}{x}\n"
            '        /* also inside */ ${ g("/* q */") }\n'
            '    """\n'
            "    val ch = '\"'\n"
            '    val t = "a ${b } d" //noinspection SpellCheckingInspection\n'
            "    return url\n"
            "}\n"
        )
        self.assertEqual(strip(src, "kotlin", "A.kt"), want)

class ShellAndContainerCases(unittest.TestCase):
    def test_shell(self):
        src = (
            "#!/usr/bin/env bash\n"
            "# shellcheck disable=SC2034\n"
            "set -euo pipefail # trailing\n"
            "echo \"a # b\" 'c # d' $# ${#arr[@]} ${x#prefix} foo#bar\n"
            "url=https://example.com/#frag\n"
            "cat <<'EOF'\n"
            "# heredoc line stays\n"
            "EOF\n"
            "cat <<<\"here # string\"\n"
            "echo one \\\n"
            "  # breaks the continuation\n"
            "echo $(echo inner # sub comment\n"
            ")\n"
        )
        want = (
            "#!/usr/bin/env bash\n"
            "# shellcheck disable=SC2034\n"
            "set -euo pipefail\n"
            "echo \"a # b\" 'c # d' $# ${#arr[@]} ${x#prefix} foo#bar\n"
            "url=https://example.com/#frag\n"
            "cat <<'EOF'\n"
            "# heredoc line stays\n"
            "EOF\n"
            "cat <<<\"here # string\"\n"
            "echo one \\\n"
            "\n"
            "echo $(echo inner\n"
            ")\n"
        )
        self.assertEqual(strip(src, "shell", "deploy.sh"), want)

    def test_workflow_yaml(self):
        src = (
            "# top comment\n"
            "name: CI  # trailing\n"
            "on:\n"
            "  push:\n"
            "    branches: [\"main#1\", 'it''s # fine']\n"
            "jobs:\n"
            "  build:\n"
            "    runs-on: ubuntu-latest\n"
            "    steps:\n"
            "      - uses: actions/checkout@0123456789abcdef0123456789abcdef01234567 # v4.2.0\n"
            "      - name: Shell\n"
            "        run: |\n"
            "          # shell comment\n"
            "          echo \"# kept\" # trailing shell comment\n"
            "          cat <<EOF\n"
            "          # heredoc stays\n"
            "          EOF\n"
            "      - name: Python\n"
            "        shell: python\n"
            "        run: |\n"
            "          # python comment stays as data\n"
            "          print(\"x\")\n"
            "      - name: Text\n"
            "        env:\n"
            "          NOTE: |\n"
            "            # not a comment, block scalar text\n"
            "        run: echo hi # yaml comment\n"
        )
        want = (
            "name: CI\n"
            "on:\n"
            "  push:\n"
            "    branches: [\"main#1\", 'it''s # fine']\n"
            "jobs:\n"
            "  build:\n"
            "    runs-on: ubuntu-latest\n"
            "    steps:\n"
            "      - uses: actions/checkout@0123456789abcdef0123456789abcdef01234567 # v4.2.0\n"
            "      - name: Shell\n"
            "        run: |\n"
            "          echo \"# kept\"\n"
            "          cat <<EOF\n"
            "          # heredoc stays\n"
            "          EOF\n"
            "      - name: Python\n"
            "        shell: python\n"
            "        run: |\n"
            "          # python comment stays as data\n"
            "          print(\"x\")\n"
            "      - name: Text\n"
            "        env:\n"
            "          NOTE: |\n"
            "            # not a comment, block scalar text\n"
            "        run: echo hi\n"
        )
        self.assertEqual(strip(src, "yaml", ".github/workflows/ci.yml"), want)

class ScopeCases(unittest.TestCase):
    def test_exclusions(self):
        excluded = [
            "backend/prisma/migrations/20260101000000_x/migration.sql",
            "backend/prisma/migrations/migration_lock.toml",
            "backend/prisma/deferred/20261120090000_x/migration.sql",
            "frontend/src/generated/client.ts",
            "frontend/lib/generated/record-completeness.json",
            "frontend/package-lock.json",
            "backend/requirements.lock",
            "android/gradlew",
            "android/gradle/wrapper/gradle-wrapper.properties",
            "frontend/public/vendor.min.js",
            "frontend/node_modules/x/index.js",
            "backend/.venv/lib/x.py",
            "README.md",
            "shared/enums.json",
            "backend/tests/fixtures/transcript/scribe_v2.json",
            "frontend/e2e/fixtures/trace-parity/MANIFEST.txt",
            "android/app/src/test/resources/dw.json",
            "android/app/src/main/assets/model-viewer/viewer.js",
            "frontend/next-env.d.ts",
            ".env",
            "infra/terraform/main.tf",
            ".claude/skills/security-audit/validate-findings.cjs",
            ".claude/skills/security-audit/validate-coverage-ledger.test.cjs",
        ]
        for rel in excluded:
            self.assertIsNotNone(sc.path_exclusion(rel), rel)
        included = {
            "backend/app/main.py": "python",
            "frontend/app/page.tsx": "tsx",
            "frontend/lib/x.ts": "ts",
            "frontend/e2e/fixtures/location.ts": "ts",
            "frontend/eslint.config.mjs": "js",
            "frontend/postcss.config.js": "jsx",
            "android/app/src/main/java/A.kt": "kotlin",
            "android/build.gradle.kts": "kotlin",
            "frontend/app/globals.css": "css",
            "backend/deploy/blue_green.sh": "shell",
            ".github/workflows/checks.yml": "yaml",
            "backend/pyproject.toml": "toml",
            "android/gradle.properties": "properties",
            "frontend/.env.local.example": "dotenv",
            ".env.example": "dotenv",
            "backend/Dockerfile": "dockerfile",
            "backend/tests/scale/seed_bench.sql": "sql",
            "android/app/src/main/res/values/strings.xml": "xml",
            "frontend/components/map/coverage/Map.tsx": "tsx",
        }
        for rel, lang in included.items():
            self.assertIsNone(sc.path_exclusion(rel), rel)
            self.assertEqual(sc.language_of(rel), lang, rel)

class CliCases(unittest.TestCase):
    def test_lex_errors_are_reported_not_written(self):
        with tempfile.TemporaryDirectory() as tmp:
            (Path(tmp) / "bad.py").write_text("def f(:\n    pass  # c\n", encoding="utf-8")
            code, _, err = run_cli("--write", "--root", tmp)
            self.assertEqual(code, 2)
            self.assertIn("bad.py: error", err)
            self.assertEqual((Path(tmp) / "bad.py").read_text(encoding="utf-8"), "def f(:\n    pass  # c\n")


class RepositorySweep(unittest.TestCase):
    def test_every_file_in_scope_strips_safely(self):
        root = sc.ROOT
        failures = []
        scanned = 0
        edited = 0
        for rel in sc.candidates(root, []):
            lang, text, reason = sc.in_scope(root, rel)
            if reason:
                continue
            scanned += 1
            try:
                new, edits = sc.strip_text(text, lang, rel)
                again, more = sc.strip_text(new, lang, rel)
            except (sc.StripError, RecursionError) as exc:
                failures.append(f"{rel}: {exc!r}")
                continue
            if more or again != new:
                failures.append(f"{rel}: not idempotent")
            if edits:
                edited += 1
        print(f"\n{scanned} file(s) in scope, {edited} with comments to strip", file=sys.stderr)
        self.assertGreater(scanned, 100)
        self.assertEqual(failures, [], "\n".join(failures))


if __name__ == "__main__":
    unittest.main()
