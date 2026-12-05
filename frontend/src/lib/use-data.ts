"use client";

import { useCallback, useEffect, useState } from "react";
import { request } from "./api";

export function useData<T>(path: string | null) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(Boolean(path));

  const reload = useCallback(async () => {
    if (!path) return;
    setLoading(true);
    setError("");
    try {
      setData(await request<T>("GET", path));
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : "Lataus epäonnistui");
    } finally {
      setLoading(false);
    }
  }, [path]);

  useEffect(() => {
    void reload();
  }, [reload]);

  return { data, error, loading, reload, setData };
}
