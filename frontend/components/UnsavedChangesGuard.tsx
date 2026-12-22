"use client";

import { createContext, useCallback, useContext, useEffect, useMemo, useRef } from "react";

export type PendingLeave = () => void;

export type LeaveInterceptor = (pending?: PendingLeave) => boolean;

type GuardApi = {
  register: (interceptor: LeaveInterceptor | null) => void;
  intercept: (pending?: PendingLeave) => boolean;
  complete: () => void;
  abandon: () => void;
};

const GuardContext = createContext<GuardApi | null>(null);

export function UnsavedChangesProvider({ children }: { children: React.ReactNode }) {
  const interceptor = useRef<LeaveInterceptor | null>(null);
  const held = useRef<PendingLeave | null>(null);

  const register = useCallback((next: LeaveInterceptor | null) => {
    interceptor.current = next;
    held.current = null;
  }, []);
  const intercept = useCallback((pending?: PendingLeave) => {
    const blocked = interceptor.current?.(pending) ?? false;
    held.current = blocked ? pending ?? null : null;
    return blocked;
  }, []);
  const complete = useCallback(() => {
    const act = held.current;
    held.current = null;
    act?.();
  }, []);
  const abandon = useCallback(() => {
    held.current = null;
  }, []);
  const value = useMemo(() => ({ register, intercept, complete, abandon }), [register, intercept, complete, abandon]);

  return <GuardContext.Provider value={value}>{children}</GuardContext.Provider>;
}

export function useLeaveInterceptor(): (pending?: PendingLeave) => boolean {
  const ctx = useContext(GuardContext);
  return useCallback((pending?: PendingLeave) => ctx?.intercept(pending) ?? false, [ctx]);
}

export function useLeaveGuard(dirty: boolean, onBlocked: (pending?: PendingLeave) => void) {
  const ctx = useContext(GuardContext);
  const latest = useRef({ dirty, onBlocked });

  useEffect(() => {
    latest.current = { dirty, onBlocked };
  });

  useEffect(() => {
    if (!ctx) return;
    ctx.register((pending) => {
      if (!latest.current.dirty) return false;
      latest.current.onBlocked(pending);
      return true;
    });
    return () => ctx.register(null);
  }, [ctx]);

  const completeLeave = useCallback(() => ctx?.complete(), [ctx]);
  const abandonLeave = useCallback(() => ctx?.abandon(), [ctx]);

  return { completeLeave, abandonLeave };
}
