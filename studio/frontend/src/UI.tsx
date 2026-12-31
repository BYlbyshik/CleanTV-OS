import type { ReactNode } from "react";
import { AlertTriangle, FolderOpen, RefreshCw } from "lucide-react";
import { format } from "./utils";
import { useStudio } from "./Studio";

export function Panel({
  title,
  extra,
  children,
  className = "",
}: {
  title?: ReactNode;
  extra?: ReactNode;
  children: ReactNode;
  className?: string;
}) {
  return (
    <section className={"panel " + className}>
      {(title || extra) && (
        <div className="row heading">
          <h2>{title}</h2>
          {extra}
        </div>
      )}
      {children}
    </section>
  );
}
export function Warnings({ items }: { items?: string[] }) {
  return items?.length ? (
    <div className="callout warn" role="note">
      <AlertTriangle size={18} />
      <div>
        {items.map((value, i) => (
          <div key={i}>{value}</div>
        ))}
      </div>
    </div>
  ) : null;
}
export function Details({ label, items }: { label: string; items?: string[] }) {
  return (
    <details>
      <summary>
        {label} <small>{items?.length ?? 0}</small>
      </summary>
      {items?.length ? (
        <ul>
          {items.map((v, i) => (
            <li key={i}>{v}</li>
          ))}
        </ul>
      ) : (
        <p>Нет доступных сведений.</p>
      )}
    </details>
  );
}
export function Facts({ rows }: { rows: [string, unknown][] }) {
  return (
    <dl>
      {rows.map(([name, value]) => (
        <div key={name}>
          <dt>{name}</dt>
          <dd>{format(value)}</dd>
        </div>
      ))}
    </dl>
  );
}
export function OpenFolder() {
  const { run, busy } = useStudio();
  return (
    <button disabled={!!busy} onClick={() => void run({ op: "open_folder" })}>
      <FolderOpen />
      Открыть папку
    </button>
  );
}
export function Refresh({ onClick, children = "Обновить" }: { onClick: () => void; children?: ReactNode }) {
  const { busy } = useStudio();
  return (
    <button className="quiet" disabled={!!busy} onClick={onClick}>
      <RefreshCw />
      {children}
    </button>
  );
}
export function useAction() {
  const { run, ask, notify } = useStudio();
  return async (
    op: "launcher_open" | "launcher_install" | "home_settings" | "screenshot" | "trim" | "reboot",
    title?: string,
    description?: string,
    danger = false,
  ) => {
    if (title && !(await ask({ title, description: description ?? "", confirm: "Продолжить", danger })))
      return;
    const text = await run({ op });
    if (text !== undefined) notify(text || "Готово");
  };
}
