"use client";

import { useState, type ReactNode } from "react";

import { FieldDialog } from "@/components/dialogs/FieldDialog";
import { ButtonRow } from "@/components/ui/ButtonRow";
import { qs } from "@/lib/questionnaire/qs";

export function useLeaveAsking(changed: boolean, onClose: () => void): { leave: () => void; question: ReactNode } {
  const [asking, setAsking] = useState(false);
  const stay = () => setAsking(false);
  return {
    leave: () => (changed ? setAsking(true) : onClose()),
    question: asking ? (
      <FieldDialog open onClose={stay} title={qs("unsavedTitle")} description={qs("unsavedBody")} role="alertdialog" tone="warning" showClose={false}>
        <ButtonRow className="mt-4">
          <button type="button" className="field-button-secondary" onClick={onClose}>
            {qs("discard")}
          </button>
          <button type="button" className="field-button" onClick={stay}>
            {qs("keepEditing")}
          </button>
        </ButtonRow>
      </FieldDialog>
    ) : null
  };
}
