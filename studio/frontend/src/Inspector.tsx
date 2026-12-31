import { useEffect, useState } from "react";
import {
  Activity,
  Camera,
  Cpu,
  Database,
  FileDown,
  MemoryStick,
  Pause,
  Play,
  Thermometer,
} from "lucide-react";
import { useStudio } from "./Studio";
import { Details, Facts, OpenFolder, Panel, Refresh, Warnings, useAction } from "./UI";
import type { Profile, Sample } from "./api";
import { format, ram, recent, size, when } from "./utils";

function Processes({ rows }: { rows: Profile["processes"] }) {
  if (!rows.length) return <p>Список процессов недоступен.</p>;
  const sorted = [...rows].sort(
    (a, b) => (b.cpu_pct ?? -1) - (a.cpu_pct ?? -1) || (b.rss_kb ?? -1) - (a.rss_kb ?? -1),
  );
  return (
    <div className="table-scroll">
      <table>
        <thead>
          <tr>
            <th>Процесс</th>
            <th>PID</th>
            <th>CPU</th>
            <th>RSS</th>
          </tr>
        </thead>
        <tbody>
          {sorted.map((row, i) => (
            <tr key={i}>
              <td>{row.name}</td>
              <td>{row.pid}</td>
              <td>{format(row.cpu_pct, "%")}</td>
              <td>{row.rss_kb != null ? size(row.rss_kb / 1024) : "—"}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function Exports() {
  const { run, busy } = useStudio();
  const [path, setPath] = useState("");
  return (
    <Panel title="Экспорт отчёта" extra={<FileDown className="accent" />}>
      <p>Studio заново прочитает сведения с устройства и скроет конфиденциальные данные в отчёте.</p>
      <div className="actions">
        {(["json", "txt", "html"] as const).map((format) => (
          <button
            key={format}
            disabled={!!busy}
            onClick={async () => {
              const result = await run({ op: "export", format });
              if (result) setPath(result);
            }}
          >
            {format.toUpperCase()}
          </button>
        ))}
        <OpenFolder />
      </div>
      {path && <p className="mono">{path}</p>}
    </Panel>
  );
}

export function Inspector({ diagnostic = false }: { diagnostic?: boolean }) {
  const { run, busy } = useStudio();
  const action = useAction();
  const [profile, setProfile] = useState<Profile>();
  async function inspect() {
    const next = await run({ op: "inspect" });
    if (next) setProfile(next);
  }
  useEffect(() => {
    void inspect();
  }, []);
  const p = profile;
  return (
    <>
      <div className="row">
        <p>
          {diagnostic
            ? "Функции, которые удалось проверить через ADB."
            : "Сведения, доступные с разрешениями текущего пользователя."}
        </p>
        <Refresh onClick={() => void inspect()}>{diagnostic ? "Проверить" : "Обновить"}</Refresh>
      </div>
      {p ? (
        <>
          <Warnings items={p.warnings} />
          {diagnostic ? (
            <>
              <Panel title="Состояние системы">
                <Facts
                  rows={[
                    ["Домашний экран", p.home],
                    ["Пакетов обнаружено", p.packages.length || null],
                    ["Активных процессов", p.processes.length || null],
                    ["Свободно памяти", size(p.ram_available_mb)],
                    ["Свободно на диске", size(p.storage_free_mb)],
                    ["Доступ root", p.root],
                    ["SELinux", p.selinux],
                    ["Verified Boot", p.verified_boot],
                    ["Загрузчик", p.bootloader],
                  ]}
                />
              </Panel>
              <Panel title="Возможности устройства">
                <Details label="Возможности" items={p.capabilities} />
                <Details label="Сетевые интерфейсы" items={p.networks} />
                <Details
                  label="Температурные датчики"
                  items={p.temperatures.map((t) => t.name + " · " + format(t.celsius, " °C"))}
                />
                <Details label="Кодеки" items={p.codecs} />
                <p>
                  Проверьте на самом телевизоре управление пультом, HDMI, звук, эфир и воспроизведение
                  защищённого видео. Наличие кодека не подтверждает работу всей цепочки.
                </p>
              </Panel>
              <Panel title="Снимок экрана">
                <p>Снимок сохранится на компьютере. Защищённое видео может быть скрыто системой.</p>
                <div className="actions">
                  <button disabled={!!busy} onClick={() => void action("screenshot")}>
                    <Camera />
                    Сохранить PNG
                  </button>
                  <OpenFolder />
                </div>
              </Panel>
            </>
          ) : (
            <>
              <div className="columns">
                <Panel title="Телевизор">
                  <Facts
                    rows={[
                      ["Производитель", p.manufacturer],
                      ["Модель", p.model],
                      ["Ревизия", p.revision],
                      ["Кодовое имя", p.codename],
                      ["Архитектура", p.abi],
                      ["Ядра", p.cores],
                      ["Частоты CPU", p.cpu_mhz.length ? p.cpu_mhz.join(", ") + " МГц" : null],
                      ["GPU", p.gpu],
                      ["Экран", p.width && p.height ? p.width + " × " + p.height : null],
                      ["Частота обновления", format(p.refresh_hz, " Гц")],
                    ]}
                  />
                </Panel>
                <Panel title="Система">
                  <Facts
                    rows={[
                      ["Android", p.android],
                      ["API", p.api],
                      ["Версия ядра", p.kernel],
                      ["Сборка", p.build],
                      ["Отпечаток", p.fingerprint],
                      ["Домашний экран", p.home],
                      ["Загрузчик", p.bootloader],
                      ["Доступ root", p.root],
                      ["SELinux", p.selinux],
                      ["Verified Boot", p.verified_boot],
                    ]}
                  />
                </Panel>
              </div>
              <Panel title="Память">
                <Facts
                  rows={[
                    ["ОЗУ", size(p.ram_total_mb)],
                    ["Доступно ОЗУ", size(p.ram_available_mb)],
                    ["Хранилище", size(p.storage_total_mb)],
                    ["Свободное место", size(p.storage_free_mb)],
                  ]}
                />
                <Details label="Разделы" items={p.partitions} />
              </Panel>
              <Panel title="Состав системы">
                <Details label="Кодеки" items={p.codecs} />
                <Details label="Сеть" items={p.networks} />
                <Details label="Возможности" items={p.capabilities} />
                <Details
                  label="Приложения"
                  items={p.packages.map(
                    (pkg) =>
                      pkg.name +
                      (pkg.system ? " · системное" : "") +
                      (pkg.enabled === false ? " · отключено" : ""),
                  )}
                />
              </Panel>
            </>
          )}
          <Panel title="Процессы">
            <Processes rows={p.processes} />
          </Panel>
        </>
      ) : !busy ? (
        <p>Нет данных с телевизора. Повторите запрос после проверки подключения.</p>
      ) : null}
      <Exports />
    </>
  );
}

function Plot({ series }: { series: Sample[] }) {
  const first = series[0].timestamp;
  const last = series.at(-1)!.timestamp;
  const rows = [
    { label: "Процессор", color: "var(--accent)", get: (s: Sample) => s.cpu_pct },
    { label: "Память", color: "var(--violet)", get: ram },
  ];
  return (
    <Panel
      title="Загрузка"
      extra={
        <div className="legend">
          {rows.map((row) => (
            <small key={row.label} style={{ color: row.color }}>
              {row.label}
            </small>
          ))}
        </div>
      }
    >
      <div className="plot">
        <svg
          viewBox="0 0 640 120"
          preserveAspectRatio="none"
          aria-label="Загрузка процессора и памяти от 0 до 100 процентов"
          role="img"
        >
          {[10, 35, 60, 85, 110].map((y) => (
            <path key={y} d={`M0 ${y}H640`} stroke="var(--line)" strokeDasharray="4 4" />
          ))}
          {rows.map(({ get, label, color }) => {
            let move = true;
            const marks = series.map((item) => {
              const value = get(item);
              if (value == null) {
                move = true;
                return null;
              }
              const x = last === first ? 320 : 4 + (632 * (item.timestamp - first)) / (last - first);
              const y = 110 - Math.min(100, Math.max(0, value));
              const point = { x, y, d: (move ? "M" : "L") + x + " " + y };
              move = false;
              return point;
            });
            return (
              <g key={label}>
                <path
                  d={marks.map((m) => m?.d).join(" ")}
                  fill="none"
                  stroke={color}
                  strokeLinejoin="round"
                  strokeWidth="2"
                  vectorEffect="non-scaling-stroke"
                />
                {marks.map((m, i) => (m ? <circle key={i} cx={m.x} cy={m.y} r="1.8" fill={color} /> : null))}
              </g>
            );
          })}
        </svg>
        <div>
          <small>100%</small>
          <small>50%</small>
          <small>0%</small>
        </div>
      </div>
      <div className="row">
        <small>{when(first)}</small>
        <small>{when(last)}</small>
      </div>
    </Panel>
  );
}

export function Summary({ sample }: { sample: Sample }) {
  const cards = [
    { label: "Процессор", value: format(sample.cpu_pct, "%"), icon: Cpu },
    { label: "Занято ОЗУ", value: format(ram(sample), "%"), icon: MemoryStick },
    { label: "Свободно", value: size(sample.storage_free_mb), icon: Database },
    { label: "Температура", value: format(sample.temperature_c, " °C"), icon: Thermometer },
  ];
  return (
    <div className="metrics">
      {cards.map(({ label, value, icon: Icon }) => (
        <div key={label}>
          <small>
            <Icon />
            {label}
          </small>
          <strong>{value}</strong>
        </div>
      ))}
    </div>
  );
}

export function Monitor() {
  const [series, setSeries] = useState<Sample[]>([]);
  const [interval, setPeriod] = useState(15);
  const [recording, setRecording] = useState(false);
  const { run, busy } = useStudio();
  async function measure() {
    const sample = await run({ op: "sample" });
    if (sample) setSeries((current) => recent([...current, sample]));
    else setRecording(false);
  }
  useEffect(() => {
    void run({ op: "history" }).then((rows) => {
      if (rows) setSeries(recent(rows));
    });
  }, []);
  useEffect(() => {
    if (!recording || busy) return;
    const id = setTimeout(() => {
      if (document.visibilityState === "visible") void measure();
      else setRecording(false);
    }, interval * 1000);
    return () => clearTimeout(id);
  }, [recording, busy, interval, run]);
  const last = series.at(-1);
  return (
    <>
      <div className="row wrap">
        <div className="actions">
          <select
            value={interval}
            aria-label="Интервал измерений"
            onChange={(event) => setPeriod(Number(event.target.value))}
          >
            {[10, 15, 30, 60].map((n) => (
              <option value={n} key={n}>
                {n} секунд
              </option>
            ))}
          </select>
          <button
            className="primary"
            disabled={!!busy}
            onClick={() => {
              if (!recording) void measure();
              setRecording(!recording);
            }}
          >
            {recording ? (
              <>
                <Pause />
                Пауза
              </>
            ) : (
              <>
                <Play />
                Старт
              </>
            )}
          </button>
        </div>
        <button disabled={!!busy} onClick={() => void measure()}>
          <Activity />
          Разовый замер
        </button>
      </div>
      {last ? (
        <>
          <small>Последнее измерение · {when(last.timestamp)}</small>
          <Summary sample={last} />
          <Warnings items={last.warnings} />
          {series.some((s) => ram(s) != null || s.cpu_pct != null) && <Plot series={series} />}
          <Panel title="Последний замер">
            <Facts
              rows={[
                ["Доступно ОЗУ", size(last.ram_available_mb)],
                ["ОЗУ всего", size(last.ram_total_mb)],
                ["Объём хранилища", size(last.storage_total_mb)],
                ["Получено по сети", last.rx_bytes == null ? null : size(last.rx_bytes / 1048576)],
                ["Отправлено по сети", last.tx_bytes == null ? null : size(last.tx_bytes / 1048576)],
              ]}
            />
          </Panel>
          <Panel title="Процессы">
            <Processes rows={last.processes} />
          </Panel>
          <Panel title="История измерений">
            <div className="table-scroll">
              <table>
                <thead>
                  <tr>
                    <th>Время</th>
                    <th>CPU</th>
                    <th>ОЗУ</th>
                    <th>Свободно</th>
                    <th>Температура</th>
                  </tr>
                </thead>
                <tbody>
                  {[...series].reverse().map((s, i) => (
                    <tr key={i}>
                      <td>{when(s.timestamp)}</td>
                      <td>{format(s.cpu_pct, "%")}</td>
                      <td>{format(ram(s), "%")}</td>
                      <td>{size(s.storage_free_mb)}</td>
                      <td>{format(s.temperature_c, " °C")}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </Panel>
        </>
      ) : (
        <Panel title="Измерений пока нет">
          <p>
            Сделайте разовый замер или начните наблюдение с выбранным интервалом. При выходе из раздела
            наблюдение остановится.
          </p>
        </Panel>
      )}
    </>
  );
}
