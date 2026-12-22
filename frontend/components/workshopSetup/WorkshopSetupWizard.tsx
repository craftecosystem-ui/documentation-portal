"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";

import { useAuth } from "@/components/AuthProvider";
import { ApiErrorState } from "@/components/DeadEnd";
import { CraftSelect } from "@/components/forms/CraftSelect";
import { DateRangeField } from "@/components/forms/DateRangeField";
import { LocationFields, type LocationInitialValues } from "@/components/forms/LocationFields";
import { FieldBlock } from "@/components/tasks/TaskPrimitives";
import { ActionGroup } from "@/components/ui/ActionGroup";
import { UnsavedChangesDialog } from "@/components/UnsavedChangesDialog";
import { useLeaveGuard } from "@/components/UnsavedChangesGuard";
import { AnnounceStep, type PreviewState } from "@/components/workshopSetup/AnnounceStep";
import { PlaceholderStep } from "@/components/workshopSetup/PlaceholderStep";
import { QuestionnaireStep } from "@/components/workshopSetup/QuestionnaireStep";
import { SetupAlreadyDone, SetupDone } from "@/components/workshopSetup/SetupDone";
import { SetupStepper } from "@/components/workshopSetup/SetupStepper";
import { TeamStep, type CopyState } from "@/components/workshopSetup/TeamStep";
import { ApiError, apiErrorMessage } from "@/lib/api";
import { requiredText, textValue, useUnsavedChanges } from "@/lib/forms";
import { handleFormEnter } from "@/lib/formNav";
import { isAdmin } from "@/lib/permissions";
import { trackAction } from "@/lib/screens/tracker";
import {
  SETUP_STEPS,
  clearStoredSetup,
  emptyDraft,
  fieldsOf,
  mergeById,
  readStoredSetup,
  setupRequest,
  stepProblem,
  teamRecipients,
  withCopiedTeam,
  withoutCopiedTeam,
  writeStoredSetup,
  type SetupDraft,
  type SetupFields,
  type TeamMember
} from "@/lib/workshopSetup/draft";
import {
  fetchDirectory,
  fetchSetupByKey,
  fetchSetupSources,
  fetchSourceRoster,
  isReusedSetupKey,
  newSetupKey,
  previewAnnouncement,
  submitSetup,
  type DirectoryPerson,
  type SetupByKey,
  type SetupResult,
  type SetupSources
} from "@/lib/workshopSetup/setup";

const LABELS = SETUP_STEPS.map((step) => step.label);
const LAST = SETUP_STEPS.length - 1;
const SEARCH_DELAY_MS = 300;
const SAVE_DELAY_MS = 250;
const SUBMIT_FAILED = "Couldn't set up the visit. Try again.";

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

function clampStep(value: number): number {
  return Math.min(Math.max(Math.trunc(value), 0), LAST);
}

function onTeamOnly(recipients: string[], team: TeamMember[]): string[] {
  const members = new Set(team.map((member) => member.userId));
  return recipients.filter((userId) => members.has(userId));
}

const pickWorkshops = (answer: SetupSources) => answer.workshops;
const pickQuestionnaires = (answer: SetupSources) => answer.questionnaires;

function useSourceSearch<T extends { id: string }>(capped: boolean, pick: (answer: SetupSources) => T[]) {
  const [term, setTerm] = useState("");
  const [found, setFound] = useState<T[]>([]);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    const wanted = term.trim();
    if (!wanted || !capped) {
      setFailed(false);
      return;
    }
    let cancelled = false;
    const timer = window.setTimeout(() => {
      fetchSetupSources(wanted)
        .then((answer) => {
          if (cancelled) return;
          setFailed(false);
          setFound((current) => mergeById(current, pick(answer)));
        })
        .catch(() => {
          if (!cancelled) setFailed(true);
        });
    }, SEARCH_DELAY_MS);
    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [term, capped, pick]);

  return { found, failed, search: setTerm };
}

export function WorkshopSetupWizard() {
  const { user } = useAuth();
  const selfId = user?.id ?? null;
  const anyone = isAdmin(user);
  const formRef = useRef<HTMLFormElement | null>(null);
  const lastForm = useRef<HTMLFormElement | null>(null);
  const sectionRefs = useRef<(HTMLElement | null)[]>([]);
  const [formKey, setFormKey] = useState(0);
  const [clientKey, setClientKey] = useState(newSetupKey);
  const [step, setStep] = useState(0);
  const [reached, setReached] = useState(0);
  const [draft, setDraft] = useState<SetupDraft>(emptyDraft);
  const [restored, setRestored] = useState<SetupFields | null>(null);
  const { dirty, markDirty, resetDirty } = useUnsavedChanges();
  const [problem, setProblem] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [result, setResult] = useState<SetupResult | null>(null);
  const [already, setAlready] = useState<SetupByKey["workshop"] | null>(null);
  const [leaveOpen, setLeaveOpen] = useState(false);
  const [sources, setSources] = useState<SetupSources | null>(null);
  const [sourcesFailure, setSourcesFailure] = useState<unknown>(null);
  const [sourcesAttempt, setSourcesAttempt] = useState(0);
  const [directory, setDirectory] = useState<DirectoryPerson[] | null>(null);
  const [directoryError, setDirectoryError] = useState<string | null>(null);
  const [directoryAttempt, setDirectoryAttempt] = useState(0);
  const [directorySearch, setDirectorySearch] = useState("");
  const [copy, setCopy] = useState<CopyState>({ loading: false, error: null });
  const [preview, setPreview] = useState<PreviewState>({ loading: false, error: null, preview: null });
  const copyGeneration = useRef(0);
  const directoryGeneration = useRef(0);
  const restoredFor = useRef<string | null>(null);
  const saveTimer = useRef<number | null>(null);
  const latest = useRef({ clientKey, step, reached, draft, keep: false });

  const finished = Boolean(result || already);
  const { completeLeave, abandonLeave } = useLeaveGuard(dirty && !finished, () => setLeaveOpen(true));

  const workshopSearch = useSourceSearch(
    Boolean(sources && sources.workshopsTotal > sources.workshops.length),
    pickWorkshops
  );
  const questionnaireSearch = useSourceSearch(
    Boolean(sources && (sources.questionnairesTotal ?? 0) > sources.questionnaires.length),
    pickQuestionnaires
  );
  const workshopList = useMemo(
    () => (sources ? mergeById(sources.workshops, workshopSearch.found) : null),
    [sources, workshopSearch.found]
  );
  const questionnaireList = useMemo(
    () => (sources ? mergeById(sources.questionnaires, questionnaireSearch.found) : null),
    [sources, questionnaireSearch.found]
  );

  useEffect(() => {
    latest.current = { clientKey, step, reached, draft, keep: dirty && !finished };
  });

  const persist = useCallback(() => {
    const state = latest.current;
    const form = formRef.current ?? lastForm.current;
    if (!selfId || !form || !state.keep) return;
    writeStoredSetup(selfId, {
      clientKey: state.clientKey,
      step: state.step,
      reached: state.reached,
      draft: state.draft,
      fields: fieldsOf(new FormData(form))
    });
  }, [selfId]);

  const schedulePersist = useCallback(() => {
    if (saveTimer.current !== null) window.clearTimeout(saveTimer.current);
    saveTimer.current = window.setTimeout(() => {
      saveTimer.current = null;
      persist();
    }, SAVE_DELAY_MS);
  }, [persist]);

  const forget = useCallback(() => {
    latest.current = { ...latest.current, keep: false };
    if (saveTimer.current !== null) window.clearTimeout(saveTimer.current);
    saveTimer.current = null;
    if (selfId) clearStoredSetup(selfId);
  }, [selfId]);

  const attachForm = useCallback((node: HTMLFormElement | null) => {
    formRef.current = node;
    if (node) lastForm.current = node;
  }, []);

  useEffect(() => {
    if (!selfId || restoredFor.current === selfId) return;
    restoredFor.current = selfId;
    const stored = readStoredSetup(selfId);
    if (!stored) return;
    setDraft(stored.draft);
    setClientKey(stored.clientKey);
    setStep(clampStep(stored.step));
    setReached(clampStep(stored.reached));
    setRestored(stored.fields);
    setFormKey((current) => current + 1);
    markDirty();
  }, [selfId, markDirty]);

  useEffect(() => {
    schedulePersist();
  }, [draft, step, reached, dirty, schedulePersist]);

  useEffect(() => {
    window.addEventListener("pagehide", persist);
    return () => {
      window.removeEventListener("pagehide", persist);
      if (saveTimer.current !== null) window.clearTimeout(saveTimer.current);
      saveTimer.current = null;
      persist();
    };
  }, [persist]);

  useEffect(() => {
    let cancelled = false;
    fetchSetupSources()
      .then((answer) => {
        if (cancelled) return;
        setSources(answer);
        setSourcesFailure(null);
      })
      .catch((error: unknown) => {
        if (!cancelled) setSourcesFailure(error);
      });
    return () => {
      cancelled = true;
    };
  }, [sourcesAttempt]);

  useEffect(() => {
    const generation = ++directoryGeneration.current;
    const timer = window.setTimeout(
      () => {
        fetchDirectory(directorySearch)
          .then((people) => {
            if (generation !== directoryGeneration.current) return;
            setDirectory(people);
            setDirectoryError(null);
          })
          .catch((error: unknown) => {
            if (generation === directoryGeneration.current) {
              setDirectoryError(failureSentence(error, "Couldn't load people."));
            }
          });
      },
      directorySearch ? SEARCH_DELAY_MS : 0
    );
    return () => window.clearTimeout(timer);
  }, [directorySearch, directoryAttempt]);

  useEffect(() => {
    if (!directoryError) return;
    const retry = () => setDirectoryAttempt((current) => current + 1);
    window.addEventListener("online", retry);
    return () => window.removeEventListener("online", retry);
  }, [directoryError]);

  function withRecipients(next: SetupDraft): SetupDraft {
    if (!next.recipientsTouched) return { ...next, recipients: teamRecipients(next.team, selfId) };
    return anyone ? next : { ...next, recipients: onTeamOnly(next.recipients, next.team) };
  }

  function update(patch: Partial<SetupDraft>) {
    markDirty();
    setProblem(null);
    setDraft((current) => {
      const next = { ...current, ...patch };
      return patch.team ? withRecipients(next) : next;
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
        setDraft((current) =>
          withRecipients({
            ...current,
            copyFromWorkshopId: workshopId,
            copiedRemoved: false,
            team: withCopiedTeam(current.team, roster)
          })
        );
        markDirty();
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

  async function openExisting(key: string) {
    try {
      const found = await fetchSetupByKey(key);
      forget();
      setAlready(found.workshop);
      resetDirty();
    } catch {
      setProblem(SUBMIT_FAILED);
    }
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
      forget();
      setResult(answer);
      if (answer.announced > 0) trackAction("share");
      resetDirty();
    } catch (error) {
      if (isReusedSetupKey(error)) await openExisting(body.clientKey);
      else setProblem(failureSentence(error, SUBMIT_FAILED));
    } finally {
      setSubmitting(false);
    }
  }

  function startAgain() {
    setDraft(emptyDraft());
    setClientKey(newSetupKey());
    setRestored(null);
    setResult(null);
    setAlready(null);
    setStep(0);
    setReached(0);
    resetDirty();
    setProblem(null);
    setCopy({ loading: false, error: null });
    setPreview({ loading: false, error: null, preview: null });
    setFormKey((current) => current + 1);
  }

  if (already) {
    return <SetupAlreadyDone workshop={already} onAnother={startAgain} />;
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

  if (!sources && sourcesFailure) {
    return (
      <ApiErrorState
        error={sourcesFailure}
        noun="setup choices"
        onRetry={() => {
          setSourcesFailure(null);
          setSourcesAttempt((current) => current + 1);
        }}
      />
    );
  }

  return (
    <>
      <SetupStepper labels={LABELS} current={step} reached={reached} onPick={goTo} />
      <form
        key={formKey}
        ref={attachForm}
        noValidate
        className="panel grid scroll-mt-28 gap-5 p-4 sm:p-5"
        onInput={() => {
          markDirty();
          setProblem(null);
          schedulePersist();
        }}
        onClick={schedulePersist}
        onPointerUp={schedulePersist}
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
            <input
              name="title"
              className="field-input"
              required
              maxLength={220}
              placeholder="Pingla field visit"
              defaultValue={restored?.title}
            />
          </label>
          <label className="grid content-start gap-1">
            <span className="field-label">Venue</span>
            <input
              name="place"
              className="field-input"
              required
              maxLength={180}
              placeholder="Village, hall or centre"
              defaultValue={restored?.place}
            />
          </label>
          <div className="md:col-span-2">
            <DateRangeField start={restored?.startDate || null} end={restored?.endDate || null} />
          </div>
        </section>

        <section
          ref={(node) => {
            sectionRefs.current[1] = node;
          }}
          hidden={step !== 1}
          aria-label="Place"
        >
          <LocationFields
            initial={(restored?.location ?? null) as LocationInitialValues | null}
            required
            onDirty={() => {
              markDirty();
              schedulePersist();
            }}
          />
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
          <QuestionnaireStep
            draft={draft}
            questionnaires={questionnaireList}
            shown={sources?.questionnaires.length ?? 0}
            total={sources?.questionnairesTotal ?? 0}
            searchFailed={questionnaireSearch.failed}
            onSearch={questionnaireSearch.search}
            onChange={update}
          />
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
            workshops={workshopList}
            workshopsShown={sources?.workshops.length ?? 0}
            workshopsTotal={sources?.workshopsTotal ?? 0}
            workshopSearchFailed={workshopSearch.failed}
            directory={directory}
            directoryError={directoryError}
            directorySearch={directorySearch}
            copy={copy}
            onCopyFrom={copyFrom}
            onWorkshopSearch={workshopSearch.search}
            onDirectorySearch={setDirectorySearch}
            onDirectoryRetry={() => {
              setDirectoryError(null);
              setDirectoryAttempt((current) => current + 1);
            }}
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
            anyone={anyone}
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
        saveLabel="Keep draft"
        description="Keep this draft to finish later, or discard it?"
        onKeepEditing={() => {
          setLeaveOpen(false);
          abandonLeave();
        }}
        onDiscard={() => {
          setLeaveOpen(false);
          forget();
          startAgain();
          completeLeave();
        }}
        onSave={() => {
          setLeaveOpen(false);
          persist();
          completeLeave();
        }}
      />
    </>
  );
}
