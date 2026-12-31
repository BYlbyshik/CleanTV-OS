import { createContext, useContext, useEffect, useRef, useState, useCallback, type ReactNode } from "react";
import { listen } from "@tauri-apps/api/event";
import { isTauri } from "@tauri-apps/api/core";
import { AlertTriangle, CheckCircle2, LoaderCircle, X } from "lucide-react";
import { execute, labelOf, type Op, type Request, type Result, type Status, type Device } from "./api";

export type Page =
  | "home"
  | "connect"
  | "system"
  | "diagnostics"
  | "monitor"
  | "optimize"
  | "apps"
  | "launcher"
  | "firmware"
  | "backup"
  | "restore"
  | "terminal"
  | "logs"
  | "settings";
export type Theme = "dark" | "light";
type Prompt = { title: string; description: string; confirm: string; danger?: boolean };
type Run = <O extends Op>(request: Request<O>) => Promise<Result<O> | undefined>;
type Entry = "upgrade" | Status["services"][number];
type Notice = { error: boolean; text: string };
type ContextType = {
  status?: Status;
  device?: Device;
  selected: string;
  select: (serial: string) => void;
  run: Run;
  ask: (prompt: Prompt) => Promise<boolean>;
  notify: (message: string, error?: boolean) => void;
  busy?: Op;
  page: Page;
  entry?: Entry;
  go: (page: Page, entry?: Entry) => void;
  theme: Theme;
  setTheme: (theme: Theme) => void;
};
const StudioContext = createContext<ContextType | null>(null);
export function useStudio() {
  const value = useContext(StudioContext);
  if (!value) throw new Error("Missing Studio provider");
  return value;
}

function Confirmation({ prompt, resolve }: { prompt: Prompt; resolve: (confirmed: boolean) => void }) {
  const dialog = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const node = dialog.current!;
    node.showModal();
    return () => node.close();
  }, []);
  return (
    <dialog ref={dialog} onCancel={() => resolve(false)} aria-labelledby="confirm-title">
      <AlertTriangle className={prompt.danger ? "danger-text" : "accent"} size={28} />
      <h2 id="confirm-title">{prompt.title}</h2>
      <p>{prompt.description}</p>
      <div className="actions end">
        <button onClick={() => resolve(false)}>Отмена</button>
        <button className={prompt.danger ? "danger" : "primary"} onClick={() => resolve(true)}>
          {prompt.confirm}
        </button>
      </div>
    </dialog>
  );
}

export function Studio({ children }: { children: ReactNode }) {
  const [theme, setTheme] = useState<Theme>(
    localStorage.getItem("cleantv.theme") === "light" ? "light" : "dark",
  );
  const [page, setPage] = useState<Page>("home");
  const [entry, setEntry] = useState<Entry>();
  const go = (next: Page, start?: Entry) => {
    setEntry(start);
    setPage(next);
  };
  const [status, setStatus] = useState<Status>();
  const [selected, select] = useState("");
  const device = status?.devices.find((d) => d.serial === selected && d.state === "device");
  const [notice, setNotice] = useState<Notice>();
  const [prompt, setPrompt] = useState<Prompt & { resolve: (ok: boolean) => void }>();
  const [busy, setBusy] = useState<Op>();
  const [detail, setDetail] = useState("");
  const active = useRef<Op | undefined>(undefined);
  const notify = useCallback((text: string, error = false) => setNotice({ error, text }), []);
  const ask = useCallback(
    (prompt: Prompt) => new Promise<boolean>((resolve) => setPrompt({ ...prompt, resolve })),
    [],
  );
  const run: Run = useCallback(
    async <O extends Op>(request: Request<O>) => {
      if (active.current) {
        notify("Дождитесь завершения текущей операции.", true);
        return;
      }
      active.current = request.op;
      setNotice(undefined);
      setBusy(request.op);
      setDetail("");
      try {
        const data = await execute(request, device?.serial);
        if (request.op === "status") setStatus(data as Status);
        return data;
      } catch (error) {
        notify(error instanceof Error ? error.message : String(error), true);
        if (request.op === "status") setStatus(undefined);
      } finally {
        active.current = undefined;
        setBusy(undefined);
      }
    },
    [device?.serial, notify],
  );
  useEffect(() => {
    document.documentElement.dataset.theme = theme;
    localStorage.setItem("cleantv.theme", theme);
  }, [theme]);
  useEffect(() => {
    if (!notice || notice.error) return;
    const id = setTimeout(() => setNotice(undefined), 8000);
    return () => clearTimeout(id);
  }, [notice]);
  useEffect(() => {
    if (!isTauri()) return;
    const unbind = listen<{ op: string; message: string }>("progress", (event) => {
      if (active.current === event.payload.op) setDetail(event.payload.message);
    });
    return () => {
      void unbind.then((dispose) => dispose()).catch(() => {});
    };
  }, []);
  useEffect(() => {
    void run({ op: "status" });
    // Initial local scan on application start. Subsequent scans use the current device.
  }, []);
  useEffect(() => {
    if (page !== "connect" || !status?.adb || busy || prompt) return;
    let live = true;
    let pending = false;
    const id = setInterval(async () => {
      if (document.visibilityState !== "visible" || pending || active.current) return;
      pending = true;
      try {
        const scan = await execute({ op: "status" });
        if (live && !active.current) setStatus(scan);
      } catch (error) {
        if (live && !active.current) {
          setStatus(undefined);
          notify(String(error), true);
        }
      } finally {
        pending = false;
      }
    }, 15000);
    return () => {
      live = false;
      clearInterval(id);
    };
  }, [page, busy, prompt, notify, status?.adb]);
  return (
    <StudioContext.Provider
      value={{ theme, setTheme, page, go, entry, status, device, selected, select, run, ask, notify, busy }}
    >
      {children}
      {prompt && (
        <Confirmation
          prompt={prompt}
          resolve={(ok) => {
            setPrompt(undefined);
            prompt.resolve(ok);
          }}
        />
      )}
      {busy && (
        <div className="progress" role="status">
          <LoaderCircle className="spin accent" />
          <div>
            <b>{labelOf(busy)}</b>
            {detail && <small>{detail}</small>}
          </div>
        </div>
      )}
      {notice && (
        <div className={`toast ${notice.error ? "error" : ""}`} role={notice.error ? "alert" : "status"}>
          {notice.error ? <AlertTriangle /> : <CheckCircle2 />}
          <span>{notice.text}</span>
          <button className="icon" aria-label="Закрыть" onClick={() => setNotice(undefined)}>
            <X />
          </button>
        </div>
      )}
    </StudioContext.Provider>
  );
}
