"use client";

import { useRouter } from "next/navigation";
import { createContext, useCallback, useContext, useEffect, useMemo, useRef } from "react";

export type PendingLeave = () => void;

export type LeaveInterceptor = (pending?: PendingLeave) => boolean;

type GuardApi = {
  register: (interceptor: LeaveInterceptor | null, links?: boolean) => void;
  intercept: (pending?: PendingLeave) => boolean;
  complete: () => void;
  abandon: () => void;
};

const GuardContext = createContext<GuardApi | null>(null);

export function UnsavedChangesProvider({ children }: { children: React.ReactNode }) {
  const interceptor = useRef<LeaveInterceptor | null>(null);
  const held = useRef<PendingLeave | null>(null);
  const asksOnLinks = useRef(false);

  const register = useCallback((next: LeaveInterceptor | null, links = false) => {
    interceptor.current = next;
    asksOnLinks.current = links;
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
  const router = useRouter();
  useEffect(() => {
    const onLink = (event: MouseEvent) => {
      if (!asksOnLinks.current || event.defaultPrevented || event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
      const link = event.target instanceof Element ? event.target.closest<HTMLAnchorElement>("a[href]") : null;
      if (!link || (link.target && link.target !== "_self") || link.hasAttribute("download")) return;
      const to = new URL(link.href, window.location.href);
      if (to.origin !== window.location.origin || to.pathname === window.location.pathname || to.pathname.startsWith("/api/")) return;
      if (!intercept(() => router.push(to.pathname + to.search + to.hash))) return;
      event.preventDefault();
      event.stopPropagation();
    };
    document.addEventListener("click", onLink, true);
    return () => document.removeEventListener("click", onLink, true);
  }, [intercept, router]);

  const value = useMemo(() => ({ register, intercept, complete, abandon }), [register, intercept, complete, abandon]);

  return <GuardContext.Provider value={value}>{children}</GuardContext.Provider>;
}

export function useLeaveInterceptor(): (pending?: PendingLeave) => boolean {
  const ctx = useContext(GuardContext);
  return useCallback((pending?: PendingLeave) => ctx?.intercept(pending) ?? false, [ctx]);
}

export function useLeaveGuard(dirty: boolean, onBlocked: (pending?: PendingLeave) => void, links = false) {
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
    }, links);
    return () => ctx.register(null);
  }, [ctx, links]);

  const completeLeave = useCallback(() => ctx?.complete(), [ctx]);
  const abandonLeave = useCallback(() => ctx?.abandon(), [ctx]);

  return { completeLeave, abandonLeave };
}
