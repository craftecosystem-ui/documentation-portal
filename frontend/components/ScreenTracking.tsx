"use client";

import { useEffect } from "react";
import { usePathname } from "next/navigation";

import { useAuth } from "@/components/AuthProvider";
import { enterPlace, flushScreenEvents, screenHidden, screenShown, setScreenConsentRefused, setScreenOwner } from "@/lib/screens/tracker";
import { usageConsentOf } from "@/lib/usage";

export function useScreenTracking() {
  const pathname = usePathname();
  const { user } = useAuth();
  const userId = user?.id ?? null;
  const refused = usageConsentOf(user) === "REFUSED";

  useEffect(() => {
    setScreenOwner(userId);
    setScreenConsentRefused(refused);
  }, [userId, refused]);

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
