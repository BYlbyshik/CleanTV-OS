import { useEffect, useState } from "react";
import {
  ArrowDownToLine,
  ArrowUpFromLine,
  ChevronRight,
  Download,
  FileUp,
  PackageSearch,
  Play,
  Power,
  Search,
  Send,
  Trash2,
} from "lucide-react";
import { useStudio } from "./Studio";
import { Details, Facts, Panel, Refresh, Warnings } from "./UI";
import type { Analysis, Package } from "./api";
import { format, group, size } from "./utils";

function SearchBox({
  value,
  setValue,
  placeholder,
}: {
  value: string;
  setValue: (value: string) => void;
  placeholder: string;
}) {
  return (
    <label className="search grow">
      <Search />
      <input
        type="search"
        aria-label={placeholder}
        placeholder={placeholder}
        value={value}
        onChange={(event) => setValue(event.target.value)}
      />
    </label>
  );
}

export function Applications() {
  const { run, busy, ask, notify, go } = useStudio();
  const [apps, setApps] = useState<Package[]>();
  const [analysis, setAnalysis] = useState<Analysis>();
  const [filter, setFilter] = useState("all");
  const [query, setQuery] = useState("");
  const selection = apps?.find((a) => a.package === analysis?.name);
  const launcher = selection?.package === "org.cleantv.launcher";
  async function load() {
    setAnalysis(undefined);
    const list = await run({ op: "packages" });
    if (list) setApps(list);
  }
  useEffect(() => {
    void load();
  }, []);
  const list = (apps ?? []).filter(
    (pkg) =>
      pkg.package.toLowerCase().includes(query.trim().toLowerCase()) &&
      (filter === "all" ||
        (filter === "user" && !pkg.system) ||
        (filter === "system" && pkg.system) ||
        (filter === "off" && !pkg.enabled)),
  );
  async function install() {
    const path = await run({ op: "choose", kind: "apk" });
    if (
      !path ||
      !(await ask({
        title: "Установить APK?",
        description:
          "Устанавливайте приложения только из доверенных источников. Совпадающая версия может быть заменена.\n" +
          path,
        confirm: "Установить",
      }))
    )
      return;
    const result = await run({ op: "install", path });
    if (result !== undefined) {
      await load();
      notify(result || "Приложение установлено");
    }
  }
  async function analyze(name: string) {
    setAnalysis(undefined);
    const data = await run({ op: "analyze", package: name });
    if (data) setAnalysis(data);
  }
  async function manage(op: "launch" | "enable" | "disable" | "uninstall") {
    if (!selection) return;
    const name = selection.package;
    const action = { launch: "Запустить", enable: "Включить", disable: "Отключить", uninstall: "Удалить" }[
      op
    ];
    const warning = {
      launch: "",
      enable: "Пакет сможет запускаться на телевизоре.",
      disable: "Приложение перестанет запускаться. Для возврата выберите «Включить».",
      uninstall:
        "Приложение и его локальные данные могут быть удалены безвозвратно. Копия APK не содержит данных.",
    }[op];
    if (
      op !== "launch" &&
      !(await ask({
        title: action + " приложение?",
        description:
          name +
          "\n" +
          (launcher && op === "uninstall"
            ? "Сначала выберите другой домашний экран и проверьте кнопку Home. Удаление активного лаунчера заблокировано.\n"
            : "") +
          warning,
        confirm: action,
        danger: op === "uninstall" || op === "disable",
      }))
    )
      return;
    const result = await run({ op, package: name });
    if (result !== undefined) {
      if (op !== "launch") await load();
      notify(result || "Готово");
    }
  }
  const a = analysis;
  return (
    <>
      <div className="row wrap">
        <div className="actions">
          <button className="primary" disabled={!!busy} onClick={() => void install()}>
            <Download />
            Установить APK
          </button>
          <button onClick={() => go("backup")}>Резервная копия</button>
        </div>
        <Refresh onClick={() => void load()} />
      </div>
      <div className="columns apps">
        <Panel
          title={
            <>
              Пакеты <span className="count">{list.length}</span>
            </>
          }
        >
          <div className="actions">
            <SearchBox value={query} setValue={setQuery} placeholder="Поиск по имени" />
            <select
              aria-label="Тип пакета"
              value={filter}
              onChange={(event) => setFilter(event.target.value)}
            >
              <option value="all">Все</option>
              <option value="user">Пользовательские</option>
              <option value="system">Системные</option>
              <option value="off">Отключённые</option>
            </select>
          </div>
          <div className="package-list">
            {apps && !list.length && <p>Пакеты не найдены.</p>}
            {list.map((pkg) => (
              <button
                key={pkg.package}
                disabled={!!busy}
                aria-pressed={a?.name === pkg.package}
                onClick={() => void analyze(pkg.package)}
              >
                <div className="grow">
                  {pkg.package}
                  <small>
                    {pkg.system ? "Системный" : "Пользовательский"}
                    {pkg.enabled ? "" : " · Отключён"}
                  </small>
                </div>
                <ChevronRight />
              </button>
            ))}
          </div>
        </Panel>
        <Panel title="Анализ пакета" extra={<PackageSearch className="accent" />}>
          {a ? (
            <>
              <h3 className="mono">{a.name}</h3>
              <Facts
                rows={[
                  ["Категория", group(a.category)],
                  ["Версия", a.version],
                  ["Включено", a.enabled],
                  ["Системное", a.system],
                  ["CPU", format(a.cpu_pct, "%")],
                  ["RSS", a.rss_kb == null ? null : size(a.rss_kb / 1024)],
                ]}
              />
              <Warnings items={a.warnings} />
              {selection && (
                <div className="actions">
                  {selection.enabled && (
                    <button disabled={!!busy} onClick={() => void manage("launch")}>
                      <Play />
                      Запустить
                    </button>
                  )}
                  {!selection.enabled && !selection.system && (
                    <button disabled={!!busy} onClick={() => void manage("enable")}>
                      <Power />
                      Включить
                    </button>
                  )}
                  {selection.system && (
                    <p>Для системных пакетов доступен только анализ и запуск включённых приложений.</p>
                  )}
                  {!selection.system && (a.category !== "critical" || launcher) && (
                    <>
                      {launcher && (
                        <p>
                          Перед удалением выберите другой домашний экран в разделе «Лаунчер» и проверьте
                          кнопку Home.
                        </p>
                      )}
                      {selection.enabled && !launcher && (
                        <button disabled={!!busy} onClick={() => void manage("disable")}>
                          <Power />
                          Отключить
                        </button>
                      )}
                      <button
                        className="danger-text"
                        disabled={!!busy}
                        onClick={() => void manage("uninstall")}
                      >
                        <Trash2 />
                        Удалить
                      </button>
                    </>
                  )}
                </div>
              )}
              <Details label="Разрешения" items={a.permissions} />
              <Details label="Экспортируемые компоненты" items={a.exported} />
              <Details label="Зависимости" items={a.dependencies} />
            </>
          ) : (
            <p>Выберите пакет из списка, чтобы проверить разрешения, зависимости и доступные действия.</p>
          )}
        </Panel>
      </div>
    </>
  );
}

export function Logs() {
  const { run, busy } = useStudio();
  const [rows, setRows] = useState(200);
  const [text, setText] = useState<string>();
  const [query, setQuery] = useState("");
  async function load() {
    const data = await run({ op: "logs", lines: rows });
    if (data !== undefined) setText(data);
  }
  useEffect(() => {
    void load();
  }, []);
  const output = query
    ? text
        ?.split("\n")
        .filter((line) => line.toLowerCase().includes(query.toLowerCase()))
        .join("\n")
    : text;
  return (
    <Panel title="Logcat" extra={<Refresh onClick={() => void load()} />}>
      <div className="actions">
        <SearchBox value={query} setValue={setQuery} placeholder="Фильтр по тексту журнала" />
        <select
          value={rows}
          aria-label="Число строк"
          onChange={(event) => setRows(Number(event.target.value))}
        >
          {[100, 200, 500, 1000].map((n) => (
            <option key={n} value={n}>
              {n} строк
            </option>
          ))}
        </select>
      </div>
      <p>Выберите объём и нажмите «Обновить». Журнал может содержать личные данные.</p>
      {text !== undefined ? (
        <pre tabIndex={0}>{output || "Нет подходящих строк."}</pre>
      ) : !busy ? (
        <p>Нет данных с телевизора.</p>
      ) : null}
    </Panel>
  );
}

export function Terminal() {
  const { run, busy, ask, notify, device } = useStudio();
  const [command, setCommand] = useState("");
  const [sessions, setSessions] = useState<{ command: string; output: string }[]>([]);
  const [remote, setRemote] = useState("/sdcard/Download/");
  const [direction, setDirection] = useState<"push" | "pull">("push");
  async function send() {
    const line = command.trim();
    if (
      !line ||
      !(await ask({
        title: "Выполнить команду на ТВ?",
        description:
          "Устройство " +
          device?.serial +
          "\n" +
          line +
          "\nКоманды оболочки могут изменить систему и удалить данные. Автоматический откат недоступен.",
        confirm: "Выполнить",
        danger: true,
      }))
    )
      return;
    const output = await run({ op: "shell", command: line });
    if (output !== undefined) {
      setSessions((rows) => [{ command: line, output }, ...rows.slice(0, 19)]);
      setCommand("");
    }
  }
  async function transfer() {
    const path = await run({ op: "choose", kind: direction === "push" ? "file" : "folder" });
    if (!path) return;
    const route = direction === "push" ? [path, remote] : [remote, path];
    if (
      !(await ask({
        title: "Передать файл?",
        description: route.join("\n→ ") + "\nОдноимённый файл может быть перезаписан.",
        confirm: "Передать",
      }))
    )
      return;
    const result = await run({ op: direction, path, remote });
    if (result !== undefined) notify(result || "Передача завершена");
  }
  return (
    <>
      <Panel
        title="ADB shell"
        extra={
          <button className="quiet" disabled={!sessions.length} onClick={() => setSessions([])}>
            Очистить вывод
          </button>
        }
      >
        <p>
          Введите команду без префикса adb shell. Каждая строка выполняется в новом процессе, вывод остаётся
          на экране до выхода из раздела.
        </p>
        <form
          className="actions"
          onSubmit={(event) => {
            event.preventDefault();
            void send();
          }}
        >
          <input
            aria-label="Команда"
            className="grow mono"
            placeholder="getprop ro.product.model"
            value={command}
            spellCheck={false}
            autoComplete="off"
            disabled={!!busy}
            onKeyDown={(event) => {
              if (event.key === "ArrowUp" && sessions.length) setCommand(sessions[0].command);
            }}
            onChange={(event) => setCommand(event.target.value)}
          />
          <button type="submit" className="primary" disabled={!!busy || !command.trim()}>
            <Send />
            Выполнить
          </button>
        </form>
        {!!sessions.length && (
          <pre tabIndex={0}>
            {sessions.map((row, i) => (
              <div key={i}>
                <b>$ {row.command}</b>
                {"\n"}
                {row.output || "Команда завершена без вывода."}
                {"\n\n"}
              </div>
            ))}
          </pre>
        )}
      </Panel>
      <Panel title="Передача файлов" extra={<FileUp className="accent" />}>
        <div className="tabs">
          <button aria-pressed={direction === "push"} onClick={() => setDirection("push")}>
            <ArrowUpFromLine />
            На телевизор
          </button>
          <button aria-pressed={direction === "pull"} onClick={() => setDirection("pull")}>
            <ArrowDownToLine />
            На компьютер
          </button>
        </div>
        <div className="fields">
          <label className="grow">
            Путь на телевизоре
            <input value={remote} spellCheck={false} onChange={(event) => setRemote(event.target.value)} />
          </label>
          <button disabled={!!busy || !remote.startsWith("/")} onClick={() => void transfer()}>
            {direction === "push" ? "Выбрать файл" : "Выбрать папку"}
          </button>
        </div>
      </Panel>
    </>
  );
}
