import { createRoot } from "react-dom/client";
import { useEffect, useRef, useState } from "react";
import {
  Activity,
  AppWindow,
  Archive,
  ArrowRight,
  Boxes,
  Cable,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  ClipboardList,
  HardDrive,
  History,
  Info,
  LayoutDashboard,
  Menu,
  Moon,
  Settings2,
  Sparkles,
  Stethoscope,
  Sun,
  Terminal as TerminalIcon,
  Tv,
  X,
  type LucideIcon,
} from "lucide-react";
import { Studio, useStudio, type Page } from "./Studio";
import { Wordmark } from "./Art";
import { Connection, Home, Preferences } from "./Connect";
import { Inspector, Monitor } from "./Inspector";
import { Backups, Firmware, Launcher, Optimizer } from "./Changes";
import { Applications, Logs, Terminal } from "./Applications";
import "@fontsource-variable/manrope";
import "./style.css";

const groups: { title: string; items: [Page, string, LucideIcon][] }[] = [
  {
    title: "Устройство",
    items: [
      ["home", "Обзор", LayoutDashboard],
      ["connect", "Подключение", Cable],
      ["system", "Система", Info],
      ["diagnostics", "Диагностика", Stethoscope],
      ["monitor", "Мониторинг", Activity],
    ],
  },
  {
    title: "Управление",
    items: [
      ["optimize", "Оптимизация", Sparkles],
      ["apps", "Приложения", Boxes],
      ["launcher", "Лаунчер", AppWindow],
      ["firmware", "Прошивка", HardDrive],
      ["backup", "Резервные копии", Archive],
      ["restore", "Восстановление", History],
    ],
  },
  {
    title: "Инструменты",
    items: [
      ["terminal", "ADB-терминал", TerminalIcon],
      ["logs", "Журналы", ClipboardList],
    ],
  },
];
const labels: Record<Page, string> = {
  ...Object.fromEntries(groups.flatMap((g) => g.items.map(([page, label]) => [page, label]))),
  settings: "Настройки",
  system: "Системная информация",
  logs: "Системные журналы",
} as Record<Page, string>;
const summaries: Partial<Record<Page, string>> = {
  system: "Просмотр модели, версии Android, памяти, экрана и доступных разделов.",
  diagnostics: "Проверка домашнего экрана, сетевых интерфейсов и системных функций.",
  monitor: "Графики загрузки процессора, использования памяти и температуры.",
  optimize: "План модернизации, выбор профиля и настройка системных анимаций.",
  apps: "Анализ, запуск и управление установленными приложениями.",
  launcher: "Установка CleanTV Launcher и выбор домашнего экрана.",
  backup: "Сохранение параметров, списка пакетов и доступных APK.",
  restore: "Возврат сохранённых параметров и восстановление приложений.",
  logs: "Просмотр и фильтрация системных событий Android.",
  terminal: "Команды Android shell и передача файлов через ADB.",
};
function Section({ page }: { page: Page }) {
  const { device, go } = useStudio();
  if (!device && summaries[page])
    return (
      <section className="locked">
        <div className="tile-icon">
          <Tv />
        </div>
        <h2>Подключите телевизор</h2>
        <p>{summaries[page]}</p>
        <button className="primary" onClick={() => go("connect")}>
          К подключению
          <ArrowRight />
        </button>
      </section>
    );
  switch (page) {
    case "home":
      return <Home />;
    case "connect":
      return <Connection />;
    case "system":
      return <Inspector />;
    case "diagnostics":
      return <Inspector diagnostic />;
    case "monitor":
      return <Monitor />;
    case "optimize":
      return <Optimizer />;
    case "apps":
      return <Applications />;
    case "launcher":
      return <Launcher />;
    case "firmware":
      return <Firmware />;
    case "backup":
      return <Backups />;
    case "restore":
      return <Backups restore />;
    case "terminal":
      return <Terminal />;
    case "logs":
      return <Logs />;
    case "settings":
      return <Preferences />;
  }
}

function Shell() {
  const { busy, theme, setTheme, page, go, device } = useStudio();
  const [collapsed, setCollapsed] = useState(false);
  const [expanded, setExpanded] = useState(false);
  const main = useRef<HTMLElement>(null);
  const themeName = theme === "light" ? "Тёмная тема" : "Светлая тема";
  useEffect(() => {
    main.current?.scrollTo(0, 0);
    setExpanded(false);
  }, [page, device?.serial]);
  function nav([id, title, Icon]: [Page, string, LucideIcon]) {
    return (
      <button
        key={id}
        title={title}
        aria-current={page === id ? "page" : undefined}
        aria-label={title}
        disabled={!!busy}
        onClick={() => {
          go(id);
          setExpanded(false);
        }}
      >
        <Icon />
        <span>{title}</span>
      </button>
    );
  }
  return (
    <div className={`shell ${collapsed ? "collapsed" : ""} ${expanded ? "expanded" : ""}`}>
      {expanded && (
        <button className="overlay" aria-label="Закрыть навигацию" onClick={() => setExpanded(false)} />
      )}
      <aside>
        <div className="brand-row">
          <Wordmark />
          <button className="icon mobile" aria-label="Закрыть меню" onClick={() => setExpanded(false)}>
            <X />
          </button>
        </div>
        <nav aria-label="Разделы Studio">
          {groups.map((g) => (
            <div key={g.title}>
              <div className="nav-caption">{g.title}</div>
              {g.items.map(nav)}
            </div>
          ))}
        </nav>
        <div className="sidebar-bottom">
          {nav(["settings", "Настройки", Settings2])}
          <div className="version">
            <small>CleanTV Studio &nbsp; v0.1.0</small>
            <button
              className="icon desktop"
              aria-label={collapsed ? "Развернуть меню" : "Свернуть меню"}
              onClick={() => setCollapsed(!collapsed)}
            >
              {collapsed ? <ChevronRight /> : <ChevronLeft />}
            </button>
          </div>
        </div>
      </aside>
      <main ref={main}>
        <div className="content">
          <header>
            <button className="icon mobile" aria-label="Открыть меню" onClick={() => setExpanded(true)}>
              <Menu />
            </button>
            <h1>{labels[page]}</h1>
            <button
              className="status"
              title={device?.serial ?? "Подключение"}
              disabled={!!busy}
              onClick={() => go("connect")}
            >
              <span className={device ? "dot active" : "dot"} />
              <span>{device?.model?.replaceAll("_", " ") || device?.serial || "Нет подключения"}</span>
              <ChevronDown />
            </button>
            <button
              className="icon theme"
              aria-label={themeName}
              title={themeName}
              onClick={() => setTheme(theme === "dark" ? "light" : "dark")}
            >
              {theme === "light" ? <Moon /> : <Sun />}
            </button>
          </header>
          <div className="stack" key={page + ":" + device?.serial} aria-busy={!!busy}>
            <Section page={page} />
          </div>
        </div>
      </main>
    </div>
  );
}

createRoot(document.getElementById("root")!).render(
  <Studio>
    <Shell />
  </Studio>,
);
