import { useEffect, useState } from "react";
import {
  Archive,
  ArrowRight,
  ChevronRight,
  ClipboardCheck,
  FileSearch,
  HardDrive,
  History,
  House,
  Lock,
  PackageCheck,
  Play,
  Settings2,
  Sparkles,
  Trash2,
  Tv,
  Usb,
} from "lucide-react";
import { useStudio } from "./Studio";
import { Details, Facts, OpenFolder, Panel, Refresh, Warnings, useAction } from "./UI";
import type { Applied, Backup, FastbootDevice, Plan, Preflight, Tier } from "./api";
import { format, ram, size, when } from "./utils";
import { Summary } from "./Inspector";

const tiers: [Tier, string][] = [
  ["safe", "Безопасный"],
  ["balanced", "Сбалансированный"],
  ["maximum", "Максимальный"],
  ["custom", "Пользовательский"],
];

export function Optimizer() {
  const { run, busy, status, device, ask, go, entry } = useStudio();
  const [profile, setProfile] = useState<Tier>("safe");
  const [scale, setScale] = useState(0.5);
  const [upgrade, setUpgrade] = useState(entry === "upgrade" && !!status?.launcher);
  const [plan, setPlan] = useState<Plan>();
  const [result, setResult] = useState<Applied>();
  const action = useAction();
  function reset() {
    setPlan(undefined);
    setResult(undefined);
  }
  async function prepare() {
    reset();
    const next = await run({ op: "plan", profile, upgrade, scale: profile === "custom" ? scale : undefined });
    if (next) setPlan(next);
  }
  useEffect(() => {
    if (entry === "upgrade") void prepare();
  }, []);
  async function apply() {
    if (
      !plan ||
      !(await ask({
        title: "Применить план?",
        description: [
          "Устройство · " + device?.serial,
          ...(plan.upgrade
            ? [
                "Будет установлен CleanTV Launcher. Выбор домашнего экрана может потребовать подтверждения на телевизоре.",
              ]
            : []),
          ...plan.changes.map((c) => c.description + " · " + format(c.from) + " → " + format(c.to)),
          "Studio создаст резервную копию доступных параметров. Дождитесь окончания операции.",
        ].join("\n"),
        confirm: "Применить",
      }))
    )
      return;
    const applied = await run({ op: "apply", id: plan.id });
    setPlan(undefined);
    if (applied) setResult(applied);
  }
  return (
    <>
      <Panel title="План изменений" extra={<Settings2 className="accent" />}>
        <p>
          Выберите профиль системных анимаций. Studio проверит исходные значения. План действует 15 минут, для
          применения потребуется подтверждение.
        </p>
        <div className="tabs">
          {tiers.map(([key, title]) => (
            <button
              key={key}
              disabled={!!busy}
              aria-pressed={profile === key}
              onClick={() => {
                setProfile(key);
                reset();
              }}
            >
              {title}
            </button>
          ))}
        </div>
        {profile === "custom" && (
          <label className="option">
            Масштаб системных анимаций
            <select
              value={scale}
              disabled={!!busy}
              onChange={(event) => {
                setScale(Number(event.target.value));
                reset();
              }}
            >
              <option value="0">Выкл.</option>
              <option value="0.5">0,5×</option>
              <option value="1">1×</option>
            </select>
          </label>
        )}
        <label className="check">
          <input
            type="checkbox"
            disabled={!!busy || !status?.launcher}
            checked={upgrade}
            onChange={(event) => {
              setUpgrade(event.target.checked);
              reset();
            }}
          />
          {status?.launcher
            ? "Включить установку CleanTV Launcher в план модернизации"
            : "CleanTV Launcher не найден в комплекте"}
        </label>
        <button className="primary" disabled={!!busy} onClick={() => void prepare()}>
          <Sparkles />
          Сформировать план
        </button>
      </Panel>
      {plan && (
        <Panel title="Предварительный просмотр" extra={<ClipboardCheck className="accent" />}>
          <Summary sample={plan.before} />
          <Warnings items={[...plan.warnings, ...plan.before.warnings]} />
          {plan.upgrade && (
            <div className="callout">
              <Tv />
              Установить CleanTV Launcher
            </div>
          )}
          {plan.changes.map((change, i) => (
            <div className="change" key={i}>
              <h3>{change.description}</h3>
              <small className="mono">{change.key}</small>
              <div className="actions mono">
                {format(change.from)} <ArrowRight />
                {format(change.to)}
              </div>
            </div>
          ))}
          {!plan.upgrade && !plan.changes.length ? (
            <p>Для этого профиля нет доступных изменений.</p>
          ) : (
            <button className="primary" disabled={!!busy} onClick={() => void apply()}>
              Создать копию и применить
              <ChevronRight />
            </button>
          )}
        </Panel>
      )}
      {result && (
        <Panel title="Результаты модернизации">
          <div className="table-scroll">
            <table>
              <thead>
                <tr>
                  <th>Измерение</th>
                  <th>CPU</th>
                  <th>ОЗУ</th>
                  <th>Свободно</th>
                  <th>Температура</th>
                </tr>
              </thead>
              <tbody>
                {[result.before, result.after].map((s, i) => (
                  <tr key={i}>
                    <td>
                      {i ? "После" : "До"} · {when(s.timestamp, true)}
                    </td>
                    <td>{format(s.cpu_pct, "%")}</td>
                    <td>{format(ram(s), "%")}</td>
                    <td>{size(s.storage_free_mb)}</td>
                    <td>{format(s.temperature_c, " °C")}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Warnings items={[...result.before.warnings, ...result.after.warnings]} />
          <ul>
            {result.checks.map((text, i) => (
              <li key={i}>{text}</li>
            ))}
          </ul>
          <Facts
            rows={[
              ["Резервная копия", result.backup],
              ["Отчёт", result.report],
            ]}
          />
          <div className="actions">
            <OpenFolder />
            <button onClick={() => go("restore")}>
              <History />
              Восстановление
            </button>
          </div>
        </Panel>
      )}
      <Panel title="Кэш приложений">
        <p>Попросить Android освободить доступное место. Содержимое кэша не входит в резервную копию.</p>
        <button
          disabled={!!busy || !!plan}
          onClick={() =>
            void action(
              "trim",
              "Очистить кэш?",
              "Android сможет удалить файлы кэша приложений. Действие необратимо.",
              true,
            )
          }
        >
          <Trash2 />
          Очистить кэш
        </button>
      </Panel>
    </>
  );
}

export function Launcher() {
  const { status, busy, go } = useStudio();
  const action = useAction();
  return (
    <>
      <Panel title="CleanTV Launcher" extra={<Tv className="accent" />}>
        <p>
          Установите домашний экран, откройте его и проверьте навигацию пультом. Затем назначьте его в
          системных настройках, если прошивка позволяет это сделать.
        </p>
        <Facts rows={[["APK в комплекте", status?.launcher ?? "Не найден"]]} />
        <div className="actions">
          {status?.launcher ? (
            <button
              className="primary"
              disabled={!!busy}
              onClick={() =>
                void action(
                  "launcher_install",
                  "Установить CleanTV Launcher?",
                  "Пакет org.cleantv.launcher будет установлен или обновлён на выбранном телевизоре.",
                )
              }
            >
              <PackageCheck />
              Установить
            </button>
          ) : (
            <button onClick={() => go("apps")}>
              Выбрать APK в приложениях
              <ChevronRight />
            </button>
          )}
          <button disabled={!!busy} onClick={() => void action("launcher_open")}>
            <Play />
            Запустить
          </button>
          <button disabled={!!busy} onClick={() => void action("home_settings")}>
            <House />
            Выбрать домашний экран
          </button>
        </div>
      </Panel>
      <Panel title="Возврат к штатному интерфейсу">
        <p>
          Откройте настройки домашнего экрана на ТВ и выберите штатный лаунчер. Убедитесь, что кнопка Home
          работает, прежде чем удалять CleanTV Launcher.
        </p>
        <button onClick={() => go("backup")}>
          <Archive />
          Резервное копирование
        </button>
      </Panel>
    </>
  );
}

export function Firmware() {
  const { run, busy, go } = useStudio();
  const [result, setResult] = useState<Preflight>();
  const [devices, setDevices] = useState<FastbootDevice[]>();
  async function scan() {
    setDevices(undefined);
    setDevices(await run({ op: "fastboot" }));
  }
  const [path, setPath] = useState("");
  async function check() {
    const file = await run({ op: "choose", kind: "image" });
    if (!file) return;
    setPath(file);
    setResult(undefined);
    const info = await run({ op: "flash", path: file });
    if (info) setResult(info);
  }
  return (
    <>
      <Panel title="Проверка образа прошивки" extra={<FileSearch className="accent" />}>
        <p>
          Выберите локальный файл, чтобы определить формат, размер и контрольную сумму SHA-256. Сравните хеш с
          опубликованным поставщиком.
        </p>
        <button className="primary" disabled={!!busy} onClick={() => void check()}>
          <HardDrive />
          Выбрать образ
        </button>
        {path && <p className="mono">{path}</p>}
        {result && (
          <>
            <Facts
              rows={[
                ["Формат", result.format],
                ["Размер", format(result.size, " Б")],
                ["После распаковки", format(result.expanded_size, " Б")],
                ["SHA-256", result.sha256],
                ["Файл .sha256", result.checksum_verified ? "Совпадает" : "Не подтверждён"],
                ["Подпись Ed25519", result.signature_verified ? "Подтверждена ключом владельца" : "Не подтверждена"],
              ]}
            />
            <Warnings items={result.blocked} />
          </>
        )}
      </Panel>
      <div className="callout warn">
        <Lock />
        <div>
          <b>Запись заблокирована</b>
          <p>
            Для записи требуется подтверждённая совместимость устройства, аппаратной ревизии и образа, а также
            проверенный способ восстановления. Эта версия поддерживает проверку файла и чтение параметров
            Fastboot.
          </p>
        </div>
      </div>
      <Panel title="Устройства Fastboot" extra={<Usb className="accent" />}>
        <p>
          Проверьте параметры подключённых по USB устройств, которые уже находятся в режиме Fastboot. Studio
          только читает данные, без перезагрузки и записи разделов.
        </p>
        <button disabled={!!busy} onClick={() => void scan()}>
          <Usb />
          Проверить Fastboot
        </button>
        {devices?.length === 0 && <p role="status">Устройства в режиме Fastboot не обнаружены.</p>}
        {devices?.map((device, i) => (
          <div className="copy" key={device.serial + i}>
            <h3 className="mono">{device.serial}</h3>
            {Object.keys(device.variables).length ? (
              <Facts rows={Object.entries(device.variables)} />
            ) : (
              <p>Параметры недоступны.</p>
            )}
            <Warnings items={device.warnings} />
          </div>
        ))}
      </Panel>
      <Panel title="Модернизация без перепрошивки">
        <p>Установите лаунчер и настройте анимации, сохранив штатное ядро и драйверы.</p>
        <button onClick={() => go("optimize")}>
          Открыть оптимизацию
          <ArrowRight />
        </button>
      </Panel>
    </>
  );
}

export function Backups({ restore = false }: { restore?: boolean }) {
  const { run, busy, ask, notify, go } = useStudio();
  const [copies, setCopies] = useState<Backup[]>();
  const [apks, setApks] = useState(false);
  const [media, setMedia] = useState(false);
  const [partitions, setPartitions] = useState(false);
  const [saved, setSaved] = useState("");
  async function load() {
    const results = await run({ op: "backups" });
    if (results) setCopies(results);
  }
  useEffect(() => {
    void load();
  }, []);
  async function backup() {
    setSaved("");
    const path = await run({ op: "backup", apks, media, partitions });
    if (path !== undefined) {
      setSaved(path);
      await load();
    }
  }
  async function apply(copy: Backup, key?: string) {
    const changes = key ? [key] : copy.changes;
    if (
      !(await ask({
        title: "Восстановить настройки?",
        description: [
          copy.model + " · " + when(copy.created),
          "Текущие значения будут заменены сохранёнными. Проверьте перечень изменений.",
          ...changes,
        ].join("\n"),
        confirm: "Восстановить",
        danger: true,
      }))
    )
      return;
    const result = await run({ op: "restore", id: copy.id, key });
    if (result !== undefined) {
      await load();
      notify(result || "Восстановление завершено");
    }
  }
  return (
    <>
      {restore ? (
        <Panel title="Параметры восстановления" extra={<History className="accent" />}>
          <p>
            Из копии можно вернуть значения системных анимаций и доступные APK отсутствующих приложений.
            Домашний экран выбирается отдельно в разделе «Лаунчер». Медиафайлы возвращаются вручную. Запись
            образов разделов заблокирована.
          </p>
        </Panel>
      ) : (
        <Panel title="Новая резервная копия" extra={<Archive className="accent" />}>
          <p>
            Сохраните доступные системные параметры, список приложений и сведения о домашнем экране на этом
            компьютере.
          </p>
          <label className="check">
            <input
              type="checkbox"
              checked={apks}
              disabled={!!busy}
              onChange={(event) => setApks(event.target.checked)}
            />
            Также сохранить доступные APK приложений
          </label>
          <label className="check">
            <input
              type="checkbox"
              checked={media}
              disabled={!!busy}
              onChange={(event) => setMedia(event.target.checked)}
            />
            Добавить медиафайлы из доступных папок Pictures, Movies, Music и DCIM в /sdcard
          </label>
          <label className="check">
            <input
              type="checkbox"
              checked={partitions}
              disabled={!!busy}
              onChange={(event) => setPartitions(event.target.checked)}
            />
            Скопировать доступные для чтения разделы boot, dtbo и vbmeta
          </label>
          {(media || partitions) && (
            <Warnings
              items={[
                "Копия может содержать личные данные. Проверьте свободное место на компьютере и дождитесь завершения длительной передачи.",
                ...(media ? ["Медиафайлы восстанавливаются вручную из папки копии."] : []),
                ...(partitions
                  ? [
                      "Разделы читаются с текущими правами. Studio не записывает образы обратно на устройство.",
                    ]
                  : []),
              ]}
            />
          )}
          <div className="actions">
            <button className="primary" disabled={!!busy} onClick={() => void backup()}>
              <Archive />
              Создать копию
            </button>
            <OpenFolder />
          </div>
          {saved && <p className="mono">{saved}</p>}
        </Panel>
      )}
      <Panel title="Копии устройства" extra={<Refresh onClick={() => void load()} />}>
        {copies?.length === 0 && <p>Для этого устройства ещё нет локальных копий.</p>}
        {copies?.map((copy) => (
          <div key={copy.id} className="copy">
            <h3>
              {copy.model} · {when(copy.created)}
            </h3>
            <small>
              {copy.id} · APK: {copy.apks}
            </small>
            <Warnings items={copy.warnings} />
            {restore ? (
              <>
                {!!copy.apkNames.length && (
                  <form
                    className="fields"
                    onSubmit={async (event) => {
                      event.preventDefault();
                      const name = new FormData(event.currentTarget).get("package")?.toString();
                      if (
                        !name ||
                        !(await ask({
                          title: "Восстановить APK?",
                          description:
                            "Установить " +
                            name +
                            " из локальной копии. Восстановление доступно только для отсутствующих приложений и не включает пользовательские данные.",
                          confirm: "Установить",
                        }))
                      )
                        return;
                      const result = await run({ op: "restore_apk", id: copy.id, package: name });
                      if (result !== undefined) notify(result || "Приложение восстановлено");
                    }}
                  >
                    <label className="grow">
                      Приложение
                      <select name="package">
                        {copy.apkNames.map((name) => (
                          <option key={name}>{name}</option>
                        ))}
                      </select>
                    </label>
                    <button type="submit" disabled={!!busy}>
                      Восстановить APK
                    </button>
                  </form>
                )}
                {copy.changes.map((key) => (
                  <div className="row rule" key={key}>
                    <span className="mono">{key}</span>
                    <button disabled={!!busy} onClick={() => void apply(copy, key)}>
                      Вернуть
                    </button>
                  </div>
                ))}
                {!!copy.changes.length ? (
                  <button disabled={!!busy} onClick={() => void apply(copy)}>
                    <History />
                    Восстановить все параметры
                  </button>
                ) : (
                  <p>В копии нет доступных параметров для восстановления.</p>
                )}
              </>
            ) : (
              <Details label="Доступно для восстановления" items={copy.changes} />
            )}
          </div>
        ))}
        <button onClick={() => go(restore ? "backup" : "restore")}>
          {restore ? "Создать копию" : "К восстановлению"}
          <ChevronRight />
        </button>
      </Panel>
    </>
  );
}
