"use client";

import { useEffect } from "react";
import { usePathname } from "next/navigation";

import { useAuth } from "@/components/AuthProvider";
import { enterPlace, flushScreenEvents, screenHidden, screenShown, setScreenOwner } from "@/lib/screens/tracker";

export function useScreenTracking() {
  const pathname = usePathname();
  const { user } = useAuth();
  const userId = user?.id ?? null;

  useEffect(() => {
    setScreenOwner(userId);
  }, [userId]);

  useEffect(() => {
    if (pathname) enterPlace(pathname);
  }, [pathname]);

  useEffect(() => {
    const onVisibility = () => (document.visibilityState === "hidden" ? screenHidden() : screenShown());
    const onOnline = () => void flushScreenEvents();
    document.addEventListener("visibilitychange", onVisibility);
    window.addEventListener("pagehide", screenHidden);
    window.addEventListener("pageshow", screenShown);
    window.addEventListener("online", onOnline);
    return () => {
      document.removeEventListener("visibilitychange", onVisibility);
      window.removeEventListener("pagehide", screenHidden);
      window.removeEventListener("pageshow", screenShown);
      window.removeEventListener("online", onOnline);
    };
  }, []);
}

export function ScreenTracking() {
  useScreenTracking();
  return null;
}
