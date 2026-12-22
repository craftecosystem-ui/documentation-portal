"use client";

import { useEffect, useRef, useState } from "react";

import { useAuth } from "@/components/AuthProvider";
import { CraftSelect } from "@/components/forms/CraftSelect";
import { DateRangeField } from "@/components/forms/DateRangeField";
import { LocationFields } from "@/components/forms/LocationFields";
import { FieldBlock } from "@/components/tasks/TaskPrimitives";
import { ActionGroup } from "@/components/ui/ActionGroup";
import { UnsavedChangesDialog } from "@/components/UnsavedChangesDialog";
import { useLeaveGuard } from "@/components/UnsavedChangesGuard";
import { AnnounceStep, type PreviewState } from "@/components/workshopSetup/AnnounceStep";
import { PlaceholderStep } from "@/components/workshopSetup/PlaceholderStep";
import { QuestionnaireStep } from "@/components/workshopSetup/QuestionnaireStep";
import { SetupDone } from "@/components/workshopSetup/SetupDone";
import { SetupStepper } from "@/components/workshopSetup/SetupStepper";
import { TeamStep, type CopyState } from "@/components/workshopSetup/TeamStep";
import { ApiError, apiErrorMessage } from "@/lib/api";
import { requiredText, textValue } from "@/lib/forms";
import { trackAction } from "@/lib/screens/tracker";
import { handleFormEnter } from "@/lib/formNav";
import {
  SETUP_STEPS,
  emptyDraft,
  setupRequest,
  stepProblem,
  teamRecipients,
  withCopiedTeam,
  withoutCopiedTeam,
  type SetupDraft
} from "@/lib/workshopSetup/draft";
import {
  fetchDirectory,
  fetchSetupSources,
  fetchSourceRoster,
  newSetupKey,
  previewAnnouncement,
  submitSetup,
  type DirectoryPerson,
  type SetupResult,
  type SetupSources
} from "@/lib/workshopSetup/setup";

const LABELS = SETUP_STEPS.map((step) => step.label);
const LAST = SETUP_STEPS.length - 1;
const SEARCH_DELAY_MS = 300;

function firstInvalid(section: HTMLElement | null): HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement | null {
  if (!section) return null;
  const fields = section.querySelectorAll<HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement>("input, textarea, select");
  for (const field of fields) {
    if (!field.disabled && !field.checkValidity()) return field;
  }
  return null;
}

function failureSentence(error: unknown, fallback: string): string {
  if (!(error instanceof ApiError)) return "Couldn't reach the server. Check the connection and try again.";
  return apiErrorMessage(error, fallback);
}

export function WorkshopSetupWizard() {
  const { user } = useAuth();
  const selfId = user?.id ?? null;
  const formRef = useRef<HTMLFormElement | null>(null);
  const sectionRefs = useRef<(HTMLElement | null)[]>([]);
  const [formKey, setFormKey] = useState(0);
  const [clientKey, setClientKey] = useState(newSetupKey);
  const [step, setStep] = useState(0);
  const [reached, setReached] = useState(0);
  const [draft, setDraft] = useState<SetupDraft>(emptyDraft);
  const [dirty, setDirty] = useState(false);
  const [problem, setProblem] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [result, setResult] = useState<SetupResult | null>(null);
  const [leaveOpen, setLeaveOpen] = useState(false);
  const [sources, setSources] = useState<SetupSources | null>(null);
  const [sourcesError, setSourcesError] = useState<string | null>(null);
  const [directory, setDirectory] = useState<DirectoryPerson[] | null>(null);
  const [directorySearch, setDirectorySearch] = useState("");
  const [copy, setCopy] = useState<CopyState>({ loading: false, error: null });
  const [preview, setPreview] = useState<PreviewState>({ loading: false, error: null, preview: null });
  const copyGeneration = useRef(0);
  const directoryGeneration = useRef(0);

  useLeaveGuard(dirty && !result, () => setLeaveOpen(true));

  useEffect(() => {
    let cancelled = false;
    fetchSetupSources()
      .then((answer) => {
        if (!cancelled) setSources(answer);
      })
      .catch((error: unknown) => {
        if (!cancelled) setSourcesError(failureSentence(error, "Couldn't load workshops and questionnaires."));
      });
    return () => {
      cancelled = true;
    };
  }, []);

  useEffect(() => {
    const generation = ++directoryGeneration.current;
    const timer = window.setTimeout(
      () => {
        fetchDirectory(directorySearch)
          .then((people) => {
            if (generation === directoryGeneration.current) setDirectory(people);
          })
          .catch(() => {
            if (generation === directoryGeneration.current) setDirectory([]);
          });
      },
      directorySearch ? SEARCH_DELAY_MS : 0
    );
    return () => window.clearTimeout(timer);
  }, [directorySearch]);

  function update(patch: Partial<SetupDraft>) {
    setDirty(true);
    setProblem(null);
    setDraft((current) => {
      const next = { ...current, ...patch };
      if (patch.team && !next.recipientsTouched) next.recipients = teamRecipients(next.team, selfId);
      return next;
    });
  }

  function copyFrom(workshopId: string) {
    const generation = ++copyGeneration.current;
    if (!workshopId) {
      setCopy({ loading: false, error: null });
      update({ copyFromWorkshopId: "", copiedRemoved: false, team: withoutCopiedTeam(draft.team) });
      return;
    }
    setCopy({ loading: true, error: null });
    fetchSourceRoster(workshopId)
      .then((roster) => {
        if (generation !== copyGeneration.current) return;
        setCopy({ loading: false, error: null });
        setDraft((current) => {
          const team = withCopiedTeam(current.team, roster);
          return {
            ...current,
            copyFromWorkshopId: workshopId,
            copiedRemoved: false,
            team,
            recipients: current.recipientsTouched ? current.recipients : teamRecipients(team, selfId)
          };
        });
        setDirty(true);
      })
      .catch((error: unknown) => {
        if (generation !== copyGeneration.current) return;
        setCopy({ loading: false, error: failureSentence(error, "Couldn't copy that team.") });
      });
  }

  function showPreview() {
    const form = formRef.current;
    if (!form) return;
    const values = new FormData(form);
    setPreview({ loading: true, error: null, preview: null });
    previewAnnouncement({
      title: requiredText(values, "title") || "Field visit",
      startDate: textValue(values, "startDate") ?? undefined,
      endDate: textValue(values, "endDate") ?? undefined,
      place: textValue(values, "place") ?? undefined,
      message: draft.message.trim() || undefined
    })
      .then((answer) => setPreview({ loading: false, error: null, preview: answer }))
      .catch((error: unknown) =>
        setPreview({ loading: false, error: failureSentence(error, "Couldn't prepare the preview."), preview: null })
      );
  }

  function checkStep(index: number): boolean {
    const form = formRef.current;
    if (!form) return false;
    const invalid = firstInvalid(sectionRefs.current[index] ?? null);
    const message = invalid ? null : stepProblem(SETUP_STEPS[index].key, draft, new FormData(form));
    if (!invalid && !message) return true;
    setStep(index);
    setProblem(message);
    if (invalid) window.requestAnimationFrame(() => invalid.reportValidity());
    return false;
  }

  function goTo(index: number) {
    setProblem(null);
    setStep(index);
    window.requestAnimationFrame(() => formRef.current?.scrollIntoView({ block: "start", behavior: "auto" }));
  }

  function next() {
    if (!checkStep(step)) return;
    const target = Math.min(step + 1, LAST);
    setReached((current) => Math.max(current, target));
    goTo(target);
  }

  async function submitAll() {
    const form = formRef.current;
    if (!form || submitting) return;
    for (let index = 0; index <= LAST; index += 1) {
      if (!checkStep(index)) return;
    }
    const body = setupRequest(new FormData(form), draft, clientKey);
    setSubmitting(true);
    setProblem(null);
    try {
      const answer = await submitSetup(body);
      setResult(answer);
      if (answer.announced > 0) trackAction("share");
      setDirty(false);
    } catch (error) {
      setProblem(failureSentence(error, "Couldn't set up the visit. Try again."));
    } finally {
      setSubmitting(false);
    }
  }

  function startAgain() {
    setDraft(emptyDraft());
    setClientKey(newSetupKey());
    setResult(null);
    setStep(0);
    setReached(0);
    setDirty(false);
    setProblem(null);
    setCopy({ loading: false, error: null });
    setPreview({ loading: false, error: null, preview: null });
    setFormKey((current) => current + 1);
  }

  if (result) {
    return (
      <SetupDone
        result={result}
        placeholderName={draft.placeholderOn ? draft.placeholderName.trim() : null}
        onAnother={startAgain}
      />
    );
  }

  return (
    <>
      <SetupStepper labels={LABELS} current={step} reached={reached} onPick={goTo} />
      {sourcesError ? (
        <div className="mb-4 rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700">{sourcesError}</div>
      ) : null}
      <form
        key={formKey}
        ref={formRef}
        noValidate
        className="panel grid scroll-mt-28 gap-5 p-4 sm:p-5"
        onInput={() => {
          setDirty(true);
          setProblem(null);
        }}
        onKeyDown={handleFormEnter}
        onSubmit={(event) => {
          event.preventDefault();
          if (step < LAST) next();
          else void submitAll();
        }}
      >
        <section
          ref={(node) => {
            sectionRefs.current[0] = node;
          }}
          hidden={step !== 0}
          aria-label="Visit"
          className="grid gap-4 md:grid-cols-2"
        >
          <label className="grid content-start gap-1">
            <span className="field-label">Title</span>
            <input name="title" className="field-input" required maxLength={220} placeholder="Pingla field visit" />
          </label>
          <label className="grid content-start gap-1">
            <span className="field-label">Venue</span>
            <input name="place" className="field-input" required maxLength={180} placeholder="Village, hall or centre" />
          </label>
          <div className="md:col-span-2">
            <DateRangeField />
          </div>
        </section>

        <section
          ref={(node) => {
            sectionRefs.current[1] = node;
          }}
          hidden={step !== 1}
          aria-label="Place"
        >
          <LocationFields initial={null} required onDirty={() => setDirty(true)} />
        </section>

        <section
          ref={(node) => {
            sectionRefs.current[2] = node;
          }}
          hidden={step !== 2}
          aria-label="Crafts"
        >
          <FieldBlock label="Crafts">
            <CraftSelect
              multiple
              value={draft.craftIds}
              onChange={(craftIds) => update({ craftIds })}
              placeholder="Choose the crafts of this visit"
              ariaLabel="Crafts"
            />
          </FieldBlock>
        </section>

        <section
          ref={(node) => {
            sectionRefs.current[3] = node;
          }}
          hidden={step !== 3}
          aria-label="Questionnaire"
        >
          <QuestionnaireStep draft={draft} questionnaires={sources?.questionnaires ?? null} onChange={update} />
        </section>

        <section
          ref={(node) => {
            sectionRefs.current[4] = node;
          }}
          hidden={step !== 4}
          aria-label="Team"
        >
          <TeamStep
            draft={draft}
            selfId={selfId}
            workshops={sources?.workshops ?? null}
            workshopsTotal={sources?.workshopsTotal ?? 0}
            directory={directory}
            directorySearch={directorySearch}
            copy={copy}
            onCopyFrom={copyFrom}
            onDirectorySearch={setDirectorySearch}
            onChange={update}
          />
        </section>

        <section
          ref={(node) => {
            sectionRefs.current[5] = node;
          }}
          hidden={step !== 5}
          aria-label="Interviewee"
        >
          <PlaceholderStep draft={draft} onChange={update} />
        </section>

        <section
          ref={(node) => {
            sectionRefs.current[6] = node;
          }}
          hidden={step !== 6}
          aria-label="Announce"
        >
          <AnnounceStep
            draft={draft}
            selfId={selfId}
            directory={directory}
            preview={preview}
            onPreview={showPreview}
            onChange={update}
          />
        </section>

        {problem ? (
          <div role="alert" className="rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm text-red-700">
            {problem}
          </div>
        ) : null}

        <ActionGroup>
          {step > 0 ? (
            <button type="button" className="field-button-secondary" disabled={submitting} onClick={() => goTo(step - 1)}>
              Back
            </button>
          ) : null}
          <button type="submit" className="field-button" disabled={submitting}>
            {step < LAST ? "Next" : submitting ? "Setting up…" : "Set up the visit"}
          </button>
        </ActionGroup>
      </form>
      <UnsavedChangesDialog
        open={leaveOpen}
        saving={submitting}
        onKeepEditing={() => setLeaveOpen(false)}
        onDiscard={() => {
          setLeaveOpen(false);
          setDirty(false);
        }}
        onSave={() => {
          setLeaveOpen(false);
          void submitAll();
        }}
      />
    </>
  );
}
