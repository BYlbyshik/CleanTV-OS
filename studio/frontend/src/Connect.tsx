import { useState, type FormEvent } from "react";
import licenses from "../NOTICE.txt?raw";
import {
  ArrowRight,
  Cable,
  Check,
  ChevronRight,
  PackageOpen,
  FileSearch,
  FolderSearch,
  HardDrive,
  HelpingHand,
  Link,
  Monitor,
  Power,
  Radar,
  ShieldCheck,
  Sun,
  Moon,
  Usb,
  Wifi,
} from "lucide-react";
import { useStudio } from "./Studio";
import { OpenFolder, Panel, Refresh, useAction, Facts } from "./UI";
import { Television } from "./Art";
import { endpoint } from "./utils";

function ADBTools() {
  const { status, run, ask, busy, notify } = useStudio();
  async function setup(local: boolean) {
    let result: string | undefined;
    if (local) {
      const path = await run({ op: "choose", kind: "adb" });
      if (
        !path ||
        !(await ask({
          title: "Использовать выбранный ADB?",
          description:
            "Studio запустит этот файл на компьютере. Выбирайте только доверенный adb из Platform Tools.\n" +
            path,
          confirm: "Использовать",
        }))
      )
        return;
      result = await run({ op: "set_adb", path });
    } else {
      if (
        !(await ask({
          title: "Вернуть встроенный ADB?",
          description: "При следующих подключениях Studio будет использовать комплектный инструмент.",
          confirm: "Вернуть",
        }))
      )
        return;
      result = await run({ op: "tools" });
    }
    if (result !== undefined) {
      if (await run({ op: "status" })) notify(result || "ADB настроен");
    }
  }
  return (
    <Panel
      title={status?.adb ? "Android Debug Bridge" : "Настройка ADB"}
      extra={<ShieldCheck className="accent" />}
    >
      {status?.adb ? (
        <Facts
          rows={[
            ["Версия", status.version],
            ["Путь к ADB", status.adb],
          ]}
        />
      ) : (
        <p>Для связи с Android TV понадобится ADB. Выберите встроенную версию или укажите свой файл.</p>
      )}
      <div className="actions">
        <button className={status?.adb ? "" : "primary"} disabled={!!busy} onClick={() => void setup(false)}>
          <PackageOpen />
          Использовать встроенный ADB
        </button>
        <button disabled={!!busy} onClick={() => void setup(true)}>
          <FolderSearch />
          Выбрать ADB
        </button>
      </div>
    </Panel>
  );
}

export function Preferences() {
  const { theme, setTheme, status } = useStudio();
  return (
    <>
      <Panel title="Оформление">
        <div className="actions">
          {(["dark", "light"] as const).map((value) => (
            <button key={value} aria-pressed={theme === value} onClick={() => setTheme(value)}>
              {value === "dark" ? (
                <>
                  <Moon />
                  Тёмная
                </>
              ) : (
                <>
                  <Sun />
                  Светлая
                </>
              )}
            </button>
          ))}
        </div>
      </Panel>
      <ADBTools />
      <Panel title="Локальные данные" extra={<OpenFolder />}>
        <p>
          История измерений, резервные копии и отчёты остаются на этом компьютере. Не передавайте содержимое
          папки третьим лицам.
        </p>
        <Facts
          rows={[
            ["Рабочая папка", status?.folder],
            ["CleanTV Launcher", status?.launcher],
          ]}
        />
        <details>
          <summary>Лицензии библиотек интерфейса</summary>
          <pre tabIndex={0}>{licenses}</pre>
        </details>
      </Panel>
    </>
  );
}

function Discovery({
  compact = false,
  service,
}: {
  compact?: boolean;
  service?: (address: string, pairing: boolean) => void;
}) {
  const { run, busy, status, device, selected, go, select, notify } = useStudio();
  const devices = status?.devices ?? [];
  const services = status?.services ?? [];
  function pick(serial: string) {
    select(serial);
    go("home");
  }
  return (
    <Panel
      title={
        <>
          Устройства <span className="count">{devices.length + services.length}</span>
        </>
      }
      extra={<Refresh onClick={() => void run({ op: "status" })}>Найти заново</Refresh>}
    >
      {!devices.length && !services.length && (
        <div className="discovery">
          <div className="signal">
            <Radar />
          </div>
          <div>
            <h3>
              {busy === "status"
                ? "Идёт поиск…"
                : !status
                  ? "Нет данных о подключении"
                  : !status.adb
                    ? "ADB не настроен"
                    : "Устройств пока нет"}
            </h3>
            <p>
              {!status?.adb
                ? "Проверьте настройки Android Debug Bridge."
                : "Подключите USB-кабель или укажите IP-адрес телевизора."}
            </p>
          </div>
          {compact && (
            <button disabled={!!busy} onClick={() => go(status?.adb ? "connect" : "settings")}>
              {status?.adb ? "Ввести адрес" : "Настроить ADB"}
              <ChevronRight />
            </button>
          )}
        </div>
      )}
      {devices.map((d) => (
        <div key={d.serial} className="device row">
          <div className="deviceIcon">{d.serial.includes(":") ? <Wifi /> : <Usb />}</div>
          <div className="grow">
            <h3>
              {d.model?.replaceAll("_", " ") || d.serial}{" "}
              {device?.serial === d.serial && <Check className="accent" />}
            </h3>
            <small>
              {d.model ? d.serial + " · " : ""}
              {d.state === "device"
                ? "Доступен"
                : d.state === "unauthorized"
                  ? "Подтвердите отладку на ТВ"
                  : d.state === "offline"
                    ? "Нет связи"
                    : d.state}
            </small>
          </div>
          {d.state === "device" &&
            (selected === d.serial && d.serial.includes(":") ? (
              <button
                disabled={!!busy}
                onClick={async () => {
                  const result = await run({ op: "disconnect" });
                  if (result === undefined) return;
                  select("");
                  await run({ op: "status" });
                  notify(result || "Соединение закрыто");
                }}
              >
                Отключить
              </button>
            ) : (
              <button
                disabled={!!busy}
                onClick={() => pick(compact && selected === d.serial ? "" : d.serial)}
              >
                {selected === d.serial ? (compact ? "Снять выбор" : "Обзор") : "Выбрать"}
                <ChevronRight />
              </button>
            ))}
        </div>
      ))}
      {services.map((s) => (
        <div className="device row" key={s.name + s.endpoint}>
          <div className="deviceIcon">
            <Wifi />
          </div>
          <div className="grow">
            <h3>{s.name}</h3>
            <small>{s.endpoint}</small>
          </div>
          <button
            disabled={!!busy}
            onClick={() => (service ? service(s.endpoint, s.pairing) : go("connect", s))}
          >
            {s.pairing ? "Сопряжение" : "Подключение"}
            <ChevronRight />
          </button>
        </div>
      ))}
    </Panel>
  );
}

export function Connection() {
  const { run, busy, status, notify, select, go, entry } = useStudio();
  const prefill = typeof entry === "object" ? entry : undefined;
  const [tab, setTab] = useState<"ip" | "pair" | "usb">(prefill?.pairing ? "pair" : "ip");
  const [ip, setIp] = useState(prefill?.endpoint.slice(0, prefill.endpoint.lastIndexOf(":")) ?? "");
  const [port, setPort] = useState(prefill?.endpoint.split(":").at(-1) ?? "5555");
  const [code, setCode] = useState("");
  const address = endpoint(ip, port);
  const pairing = tab === "pair";
  const valid = !!address && (!pairing || /^\d{6}$/.test(code));
  async function connect(event: FormEvent) {
    event.preventDefault();
    if (!address || !valid) return;
    const result = await run(pairing ? { op: "pair", address, code } : { op: "connect", address });
    setCode("");
    if (result === undefined) return;
    if (pairing) {
      setTab("ip");
      setPort("");
    }
    const current = await run({ op: "status" });
    if (!current) return;
    if (!pairing && current.devices.some((d) => d.state === "device" && d.serial === address)) {
      select(address);
      go("home");
    }
    notify(
      pairing
        ? "Сопряжение выполнено. Введите порт подключения с основного экрана беспроводной отладки."
        : result || "Проверьте запрос на телевизоре.",
    );
  }
  function changeTab(next: typeof tab) {
    if (tab !== next) {
      setTab(next);
      setCode("");
      setPort(next === "ip" ? "5555" : "");
    }
  }
  return (
    <>
      {status && !status.adb && <ADBTools />}
      <Panel title="Новое подключение">
        <div className="tabs">
          <button aria-pressed={tab === "ip"} onClick={() => changeTab("ip")}>
            <Wifi />
            По сети
          </button>
          <button aria-pressed={pairing} onClick={() => changeTab("pair")}>
            <Link />
            Сопряжение
          </button>
          <button aria-pressed={tab === "usb"} onClick={() => changeTab("usb")}>
            <Cable />
            USB
          </button>
        </div>
        {tab === "usb" ? (
          <p>
            Используйте порт с поддержкой отладки и кабель передачи данных. На телевизоре разрешите отладку с
            этого компьютера. Затем найдите устройство в списке ниже.
          </p>
        ) : (
          <form onSubmit={connect}>
            <p>
              {pairing
                ? "На экране беспроводной отладки выберите сопряжение по коду. Укажите временный порт и шестизначный код с телевизора."
                : "Введите адрес телевизора в локальной сети и порт отладки. После сопряжения используйте основной порт подключения."}
            </p>
            <div className="fields">
              <label className="grow">
                IP-адрес
                <input
                  autoComplete="off"
                  placeholder="192.168.1.10"
                  value={ip}
                  onChange={(event) => setIp(event.target.value)}
                  required
                />
              </label>
              <label>
                Порт
                <input
                  inputMode="numeric"
                  placeholder="Порт"
                  value={port}
                  onChange={(event) => setPort(event.target.value)}
                  maxLength={5}
                  required
                />
              </label>
              {pairing && (
                <label>
                  Код
                  <input
                    type="password"
                    autoComplete="off"
                    inputMode="numeric"
                    maxLength={6}
                    value={code}
                    onChange={(event) => setCode(event.target.value)}
                    required
                  />
                </label>
              )}
              <button type="submit" className="primary" disabled={!valid || !!busy || !status?.adb}>
                {pairing ? "Связать" : "Подключить"}
                <ArrowRight />
              </button>
            </div>
            {ip && port && !address && (
              <small className="danger-text">Нужен IP-адрес и порт от 1 до 65535.</small>
            )}
          </form>
        )}
      </Panel>
      <Discovery
        service={(address, pairing) => {
          const index = address.lastIndexOf(":");
          changeTab(pairing ? "pair" : "ip");
          setIp(address.slice(0, index));
          setPort(address.slice(index + 1));
          requestAnimationFrame(() => document.querySelector("form")?.scrollIntoView({ block: "center" }));
        }}
      />
      <Help />
    </>
  );
}

function Help() {
  return (
    <Panel title="Как включить отладку" extra={<HelpingHand className="accent" />}>
      <ol className="instructions">
        <li>В настройках телевизора откройте «Об устройстве» и нажмите на номер сборки семь раз.</li>
        <li>В разделе «Для разработчиков» включите отладку по USB или по сети, если она доступна.</li>
        <li>Разрешите доступ только своему компьютеру. После работы выключите отладку.</li>
      </ol>
    </Panel>
  );
}

export function Hero() {
  const { device, go, status, selected, busy } = useStudio();
  const action = useAction();
  const missing = !!status && !status.adb;
  return (
    <section className="hero">
      <div className="hero-body">
        <div className="kicker">
          <Monitor size={17} />
          Android TV
        </div>
        <h2>
          {device
            ? device.model?.replaceAll("_", " ") || device.serial
            : selected
              ? "Связь потеряна"
              : "Подключите телевизор"}
        </h2>
        <p>
          {device
            ? device.serial
            : missing
              ? "Для первого подключения настройте ADB в CleanTV Studio."
              : "Управляйте Android TV по локальной сети или через USB."}
        </p>
        <div className="actions">
          {device ? (
            <>
              <button disabled={!!busy} className="primary" onClick={() => go("optimize", "upgrade")}>
                Модернизация
                <ArrowRight />
              </button>
              <button
                disabled={!!busy}
                className="ghost"
                title="Перезагрузить телевизор"
                onClick={() =>
                  void action(
                    "reboot",
                    "Перезагрузить телевизор?",
                    "Соединение прервётся. Дождитесь загрузки и обновите список устройств.",
                    true,
                  )
                }
              >
                <Power />
                Перезапуск
              </button>
            </>
          ) : (
            <button className="primary" disabled={!!busy} onClick={() => go("connect")}>
              {missing ? "Настроить подключение" : "Подключить ТВ"}
              <ArrowRight />
            </button>
          )}
        </div>
      </div>
      <div className="art">
        <Television />
      </div>
    </section>
  );
}
export function Home() {
  const { device, go, busy } = useStudio();
  const shortcuts = device
    ? ([
        { to: "diagnostics", icon: FileSearch, title: "Диагностика", text: "Проверка системы" },
        { to: "monitor", icon: Radar, title: "Мониторинг", text: "Текущая нагрузка" },
        { to: "backup", icon: HardDrive, title: "Резервная копия", text: "Сохранить настройки" },
      ] as const)
    : ([
        { to: "connect", icon: Cable, title: "Как подключить", text: "Отладка и сопряжение" },
        { to: "firmware", icon: FileSearch, title: "Проверить образ", text: "Формат и хеш файла" },
        { to: "settings", icon: FolderSearch, title: "Локальные данные", text: "Отчёты и копии" },
      ] as const);
  return (
    <>
      <Hero />
      <Discovery compact />
      <div className="shortcuts">
        {shortcuts.map(({ to, icon: Icon, title, text }) => (
          <button className="shortcut" disabled={!!busy} key={to} onClick={() => go(to)}>
            <div className="tile-icon">
              <Icon />
            </div>
            <span>
              <b>{title}</b>
              <small>{text}</small>
            </span>
            <ChevronRight className="chevron" />
          </button>
        ))}
      </div>
    </>
  );
}
