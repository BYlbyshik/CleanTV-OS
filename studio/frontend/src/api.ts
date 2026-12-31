import { invoke, isTauri } from "@tauri-apps/api/core";

export type Device = { serial: string; state: string; model?: string | null };
export type Status = {
  adb: string | null;
  version: string | null;
  launcher: string | null;
  folder: string;
  devices: Device[];
  services: { name: string; endpoint: string; pairing: boolean }[];
};
type Nullable<T> = T | null;
type Process = { name: string; pid: number; cpu_pct: Nullable<number>; rss_kb: Nullable<number> };
type Resources = {
  ram_total_mb: Nullable<number>;
  ram_available_mb: Nullable<number>;
  storage_total_mb: Nullable<number>;
  storage_free_mb: Nullable<number>;
  processes: Process[];
  warnings: string[];
};
export type Profile = Resources & {
  manufacturer: Nullable<string>;
  model: Nullable<string>;
  revision: Nullable<string>;
  codename: Nullable<string>;
  abi: Nullable<string>;
  gpu: Nullable<string>;
  android: Nullable<string>;
  kernel: Nullable<string>;
  build: Nullable<string>;
  fingerprint: Nullable<string>;
  bootloader: Nullable<string>;
  selinux: Nullable<string>;
  verified_boot: Nullable<string>;
  home: Nullable<string>;
  cores: Nullable<number>;
  api: Nullable<number>;
  width: Nullable<number>;
  height: Nullable<number>;
  refresh_hz: Nullable<number>;
  root: Nullable<boolean>;
  cpu_mhz: number[];
  packages: { name: string; system: Nullable<boolean>; enabled: Nullable<boolean> }[];
  temperatures: { name: string; celsius: number }[];
  partitions: string[];
  codecs: string[];
  networks: string[];
  capabilities: string[];
};
export type Sample = Resources & {
  timestamp: number;
  cpu_pct: Nullable<number>;
  temperature_c: Nullable<number>;
  rx_bytes: Nullable<number>;
  tx_bytes: Nullable<number>;
};
export type Package = { package: string; system: boolean; enabled: boolean };
export type Analysis = {
  name: string;
  category: string;
  version: Nullable<string>;
  enabled: Nullable<boolean>;
  system: Nullable<boolean>;
  permissions: string[];
  exported: string[];
  dependencies: string[];
  warnings: string[];
  cpu_pct: Nullable<number>;
  rss_kb: Nullable<number>;
};
export type Tier = "safe" | "balanced" | "maximum" | "custom";
export type Plan = {
  id: string;
  profile: Tier;
  changes: { key: string; from: unknown; to: unknown; description: string }[];
  warnings: string[];
  before: Sample;
  device: string;
  upgrade: boolean;
};
export type Applied = { backup: string; before: Sample; after: Sample; checks: string[]; report: string };
export type Backup = {
  id: string;
  created: number;
  model: string;
  changes: string[];
  apks: number;
  apkNames: string[];
  warnings: string[];
};
export type FastbootDevice = { serial: string; variables: Record<string, string>; warnings: string[] };
export type Preflight = {
  size: number;
  expanded_size: number | null;
  sha256: string;
  checksum_verified: boolean;
  signature_verified: boolean;
  format: string;
  blocked: string[];
};
type PathArgs = { path: string };
type PkgArgs = { package: string };
type Args = {
  connect: { address: string };
  pair: { address: string; code: string };
  choose: { kind: "apk" | "image" | "adb" | "file" | "folder" };
  set_adb: PathArgs;
  export: { format: "json" | "txt" | "html" };
  analyze: PkgArgs;
  logs: { lines: number };
  shell: { command: string };
  pull: PathArgs & { remote: string };
  push: PathArgs & { remote: string };
  install: PathArgs;
  uninstall: PkgArgs;
  disable: PkgArgs;
  restore_apk: PkgArgs & { id: string };
  launch: PkgArgs;
  enable: PkgArgs;
  flash: PathArgs;
  plan: { profile: Tier; scale?: number; upgrade: boolean };
  apply: { id: string };
  backup: { apks?: boolean; media?: boolean; partitions?: boolean };
  restore: { id: string; key?: string };
};
type Results = {
  status: Status;
  choose: string | null;
  inspect: Profile;
  sample: Sample;
  history: Sample[];
  packages: Package[];
  analyze: Analysis;
  flash: Preflight;
  fastboot: FastbootDevice[];
  plan: Plan;
  apply: Applied;
  backups: Backup[];
};
const labels = {
  status: "Поиск устройств",
  connect: "Подключение",
  pair: "Сопряжение",
  disconnect: "Отключение",
  tools: "Проверка встроенного ADB",
  choose: "Выбор файла",
  set_adb: "Проверка ADB",
  inspect: "Сбор системной информации",
  export: "Экспорт отчёта",
  sample: "Измерение нагрузки",
  history: "Чтение истории",
  packages: "Обновление списка приложений",
  analyze: "Анализ пакета",
  logs: "Получение Logcat",
  shell: "Выполнение команды",
  screenshot: "Сохранение снимка",
  pull: "Получение файла",
  push: "Передача файла",
  reboot: "Перезагрузка",
  install: "Установка APK",
  uninstall: "Удаление приложения",
  disable: "Отключение приложения",
  restore_apk: "Восстановление APK",
  launch: "Запуск приложения",
  enable: "Включение приложения",
  launcher_install: "Установка CleanTV Launcher",
  launcher_open: "Запуск CleanTV Launcher",
  home_settings: "Открытие настроек",
  open_folder: "Открытие папки",
  flash: "Проверка образа",
  fastboot: "Чтение сведений Fastboot",
  plan: "Формирование плана",
  apply: "Применение изменений",
  backup: "Резервное копирование",
  backups: "Чтение резервных копий",
  restore: "Восстановление",
  trim: "Очистка кэша",
};
export type Op = keyof typeof labels;
export type Request<O extends Op> = { op: O } & (O extends keyof Args ? Args[O] : unknown);
export type Result<O extends Op> = O extends keyof Results ? Results[O] : string;
export const labelOf = (op: Op) => labels[op];
export const localOps = new Set<Op>([
  "status",
  "connect",
  "pair",
  "tools",
  "choose",
  "set_adb",
  "open_folder",
  "flash",
  "fastboot",
]);
export async function execute<O extends Op>(request: Request<O>, serial?: string) {
  if (!isTauri()) throw new Error("Для доступа к ADB откройте настольное приложение CleanTV Studio.");
  if (!serial && !localOps.has(request.op)) throw new Error("Сначала выберите подключённый телевизор.");
  return invoke<Result<O>>("execute", {
    request: localOps.has(request.op) ? request : { ...request, serial },
  });
}
