"use client";

import { Plus, Trash2 } from "lucide-react";

import { Toggle } from "@/components/ui/Toggle";
import { QUESTIONS_MAX, SECTIONS_MAX, blankSection } from "@/lib/workshopSetup/draft";
import type { SetupQuestion, SetupSection } from "@/lib/workshopSetup/setup";

function replaceAt<T>(items: T[], index: number, next: T): T[] {
  return items.map((item, at) => (at === index ? next : item));
}

function removeAt<T>(items: T[], index: number): T[] {
  return items.filter((_, at) => at !== index);
}

function QuestionRow({
  question,
  number,
  removable,
  onChange,
  onRemove
}: {
  question: SetupQuestion;
  number: string;
  removable: boolean;
  onChange: (next: SetupQuestion) => void;
  onRemove: () => void;
}) {
  return (
    <li className="grid gap-2 rounded-md border border-line-200 bg-card p-3">
      <div className="flex items-start gap-2">
        <span className="mt-2.5 w-8 shrink-0 text-xs font-semibold text-ink-500" aria-hidden>
          {number}
        </span>
        <input
          className="field-input"
          value={question.prompt}
          maxLength={4000}
          aria-label={`Question ${number}`}
          placeholder="Ask a question"
          onChange={(event) => onChange({ ...question, prompt: event.target.value })}
        />
        {removable ? (
          <button
            type="button"
            className="field-button-secondary shrink-0 px-3"
            aria-label={`Remove question ${number}`}
            onClick={onRemove}
          >
            <Trash2 className="h-4 w-4" aria-hidden />
          </button>
        ) : null}
      </div>
      <Toggle
        label="Required"
        checked={question.isRequired}
        onChange={(isRequired) => onChange({ ...question, isRequired })}
      />
    </li>
  );
}

export function SectionsBuilder({
  sections,
  onChange
}: {
  sections: SetupSection[];
  onChange: (next: SetupSection[]) => void;
}) {
  return (
    <div className="grid gap-4">
      {sections.map((section, sectionIndex) => {
        const letter = String(sectionIndex + 1);
        return (
          <section key={sectionIndex} className="section-band grid gap-3 p-4" aria-label={`Section ${letter}`}>
            <div className="flex items-start gap-2">
              <input
                className="field-input font-medium"
                value={section.title}
                maxLength={200}
                aria-label={`Section ${letter} title`}
                placeholder={`Section ${letter} title`}
                onChange={(event) => onChange(replaceAt(sections, sectionIndex, { ...section, title: event.target.value }))}
              />
              {sections.length > 1 ? (
                <button
                  type="button"
                  className="field-button-secondary shrink-0 px-3"
                  aria-label={`Remove section ${letter}`}
                  onClick={() => onChange(removeAt(sections, sectionIndex))}
                >
                  <Trash2 className="h-4 w-4" aria-hidden />
                </button>
              ) : null}
            </div>
            <ol className="grid gap-2">
              {section.questions.map((question, questionIndex) => (
                <QuestionRow
                  key={questionIndex}
                  question={question}
                  number={`${letter}.${questionIndex + 1}`}
                  removable={section.questions.length > 1}
                  onChange={(next) =>
                    onChange(
                      replaceAt(sections, sectionIndex, {
                        ...section,
                        questions: replaceAt(section.questions, questionIndex, next)
                      })
                    )
                  }
                  onRemove={() =>
                    onChange(
                      replaceAt(sections, sectionIndex, { ...section, questions: removeAt(section.questions, questionIndex) })
                    )
                  }
                />
              ))}
            </ol>
            <div>
              <button
                type="button"
                className="field-button-secondary"
                disabled={section.questions.length >= QUESTIONS_MAX}
                onClick={() =>
                  onChange(
                    replaceAt(sections, sectionIndex, {
                      ...section,
                      questions: [...section.questions, { prompt: "", isRequired: false }]
                    })
                  )
                }
              >
                <Plus className="h-4 w-4" aria-hidden />
                Add question
              </button>
            </div>
          </section>
        );
      })}
      <div>
        <button
          type="button"
          className="field-button-secondary"
          disabled={sections.length >= SECTIONS_MAX}
          onClick={() => onChange([...sections, blankSection()])}
        >
          <Plus className="h-4 w-4" aria-hidden />
          Add section
        </button>
      </div>
    </div>
  );
}
