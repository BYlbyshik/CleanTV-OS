import type { Sample } from "./api";

export function format(value: unknown, unit = "") {
  if (value == null || value === "") return "—";
  if (typeof value === "boolean") return value ? "Да" : "Нет";
  if (typeof value === "number")
    return Number.isFinite(value) ? value.toLocaleString("ru-RU", { maximumFractionDigits: 1 }) + unit : "—";
  if (typeof value === "object") return JSON.stringify(value);
  return String(value) + unit;
}
export function size(mb?: number | null) {
  return mb != null && mb >= 1024 ? format(mb / 1024, " ГБ") : format(mb, " МБ");
}
export function ram(sample: Pick<Sample, "ram_total_mb" | "ram_available_mb">) {
  const { ram_total_mb: total, ram_available_mb: free } = sample;
  return total != null && free != null && total > 0 && free >= 0 && total >= free
    ? 100 * (1 - free / total)
    : null;
}
export function when(timestamp: number, short = false) {
  return new Date(timestamp * 1000).toLocaleString("ru-RU", {
    dateStyle: short ? undefined : "short",
    timeStyle: "medium",
  });
}
export function recent(samples: Sample[], limit = 90) {
  return [...samples].sort((a, b) => a.timestamp - b.timestamp).slice(-limit);
}
export function endpoint(host: string, port: string) {
  const validPort = /^\d{1,5}$/.test(port) && +port >= 1 && +port <= 65535;
  const ip = host.trim();
  if (!validPort) return null;
  if (ip.includes(":")) {
    const raw = ip.startsWith("[") && ip.endsWith("]") ? ip.slice(1, -1) : ip;
    if (!/^[a-f0-9:.]+$/i.test(raw)) return null;
    try {
      const normalized = new URL("http://[" + raw + "]/").hostname;
      if (normalized === "[::]" || normalized.startsWith("[ff")) return null;
      return normalized + ":" + Number(port);
    } catch {
      return null;
    }
  }
  if (!/^(?:\d{1,3}\.){3}\d{1,3}$/.test(ip)) return null;
  const octets = ip.split(".").map(Number);
  if (octets.some((n) => n > 255) || !octets.some(Boolean) || octets[0] >= 224) return null;
  return octets.join(".") + ":" + Number(port);
}
export function group(name: string) {
  const names: Record<string, string> = {
    critical: "Критическая система",
    manufacturer: "Производитель",
    advertising: "Реклама",
    analytics: "Аналитика",
    preinstalled: "Предустановленное",
    user: "Пользовательское",
    unknown: "Неизвестно",
  };
  return names[name] ?? name;
}
