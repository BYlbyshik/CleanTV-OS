import { describe, expect, it } from "vitest";
import { endpoint, format, ram, recent, size } from "./utils";
import type { Sample } from "./api";
import { execute } from "./api";

describe("Подготовка адреса", () => {
  it("обрабатывает пробелы и раздельный порт", () => {
    expect(endpoint(" 192.168.01.250 ", "5555")).toBe("192.168.1.250:5555");
    expect(endpoint("[fd00::7]", "3333")).toBe("[fd00::7]:3333");
    expect(endpoint("fd00::7", "3333")).toBe("[fd00::7]:3333");
    expect(endpoint("192.168.0.2:5555", "3333")).toBeNull();
    expect(endpoint("::", "5555")).toBeNull();
    expect(endpoint("0.0.0.0", "5555")).toBeNull();
  });
  it.each([
    ["example.org", "5555"],
    ["127.0.0.1", "0"],
    ["192.168.300.2", "80"],
    ["192.168.2.3", "65536"],
    ["10.0.0.2;", "22"],
  ])("отклоняет %s %s", (ip, port) => {
    expect(endpoint(ip, port)).toBeNull();
  });
});
describe("Измерения устройства", () => {
  it("отличает отсутствие значения от нуля", () => {
    expect(format(null, "%")).toBe("—");
    expect(format(0, "%")).toBe("0%");
    expect(format(false)).toBe("Нет");
    expect(size(2048)).toBe("2 ГБ");
    expect(ram({ ram_total_mb: 100, ram_available_mb: null })).toBeNull();
    expect(ram({ ram_total_mb: 100, ram_available_mb: 200 })).toBeNull();
    expect(ram({ ram_total_mb: 100, ram_available_mb: 25 })).toBe(75);
  });
  it("показывает новые замеры последними", () => {
    const samples = [6, 4, 5].map((timestamp) => ({ timestamp }) as Sample);
    expect(recent(samples, 2).map((s) => s.timestamp)).toEqual([5, 6]);
    expect(samples[0].timestamp).toBe(6);
  });
});
it("не выполняет операции из обычного браузера", async () => {
  await expect(execute({ op: "shell", command: "id" })).rejects.toThrow("настольное приложение");
});
