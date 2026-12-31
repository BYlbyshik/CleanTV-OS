// Isolated browser smoke tests. Mock IPC is injected into the test context only.
// The production bundle has no fallback adapter and never fabricates device data.
import assert from "node:assert/strict";
import { mkdir, readFile } from "node:fs/promises";
import { chromium } from "playwright-core";

await mkdir(".visual", { recursive: true });
const browser = await chromium.launch({ channel: process.env.CHROME_CHANNEL || "chrome", headless: true });
try {
  const page = await browser.newPage({ viewport: { width: 1240, height: 800 } });
  const failures = [];
  page.on("pageerror", (error) => failures.push(error.message));
  page.on("console", (msg) => {
    if (msg.type() === "error") failures.push(msg.text());
  });
  await page.route("**/*", async (route) => {
    const url = new URL(route.request().url());
    const path = url.pathname === "/" ? "/index.html" : url.pathname;
    if (url.origin !== "http://localhost" || !/^\/(index\.html|assets\/[\w.-]+)$/.test(path)) {
      failures.push(url.origin + path);
      return route.abort();
    }
    const ext = path.split(".").pop();
    return route.fulfill({
      body: await readFile("dist" + path),
      contentType: { js: "text/javascript", css: "text/css", html: "text/html", woff2: "font/woff2" }[ext],
    });
  });
  await page.addInitScript(() => {
    window.isTauri = true;
    window.calls = [];
    let connected = false;
    const sample = {
      timestamp: 1,
      cpu_pct: null,
      ram_total_mb: null,
      ram_available_mb: null,
      processes: [],
      warnings: [],
    };
    window.__TAURI_INTERNALS__ = {
      transformCallback: () => 1,
      invoke: async (name, args) => {
        if (name.startsWith("plugin:event|")) return 1;
        if (name !== "execute") throw new Error(name);
        const { op } = args.request;
        window.calls.push(op);
        switch (op) {
          case "status":
            return {
              adb: "adb",
              folder: "local",
              version: "adb",
              launcher: "launcher.apk",
              devices: connected ? [{ serial: "192.168.1.15:5555", state: "device", model: "TEST_TV" }] : [],
              services: [],
            };
          case "connect":
            connected = true;
            return "Connected";
          case "history":
            return [sample];
          case "inspect":
            return { packages: [], cpu_mhz: [], temperatures: [], processes: [], warnings: [] };
          case "packages":
            return [{ package: "test.app", system: false, enabled: true }];
          case "analyze":
            return {
              name: "test.app",
              category: "user",
              dependencies: [],
              permissions: [],
              exported: [],
              warnings: [],
            };
          case "logs":
            return "test log";
          case "plan":
            return {
              id: "test",
              before: sample,
              changes: [{ key: "duration", from: 1, to: 0.5, description: "test" }],
              warnings: [],
            };
          case "fastboot":
            if ("serial" in args.request) throw new Error("Fastboot must not reuse ADB serial");
            return connected
              ? [
                  {
                    serial: "test-usb",
                    variables: { product: "TEST_FASTBOOT" },
                    warnings: ["test fastboot warning"],
                  },
                ]
              : [];
          case "backup":
            window.backupArgs = args.request;
            return "test backup result";
          case "backups":
            return [
              {
                id: "test",
                model: "test",
                created: 1,
                apks: 1,
                apkNames: ["test.app"],
                changes: ["scale"],
                warnings: ["test backup warning"],
              },
            ];
          default:
            throw new Error("Unexpected action " + op);
        }
      },
    };
  });
  page.setDefaultTimeout(4500);
  await page.goto("http://localhost");
  await page.getByText("Устройств пока нет").waitFor();
  await page.evaluate(() => document.fonts.ready);
  const screenshot = async (name) =>
    page.screenshot({ path: ".visual/" + name + ".png", animations: "disabled" });
  const button = (name, root = page) => root.getByRole("button", { name, exact: true });
  const nav = page.getByRole("navigation");
  const checkWidth = async () => {
    assert.ok(
      await page.locator("main").evaluate((el) => el.clientWidth >= el.scrollWidth - 1),
      await page.locator("h1").textContent(),
    );
  };
  await screenshot("home");
  await button("Светлая тема").click();
  await screenshot("light");
  await button("Тёмная тема").click();
  await button("Прошивка", nav).click();
  await button("Проверить Fastboot").click();
  await page.getByText("Устройства в режиме Fastboot не обнаружены.").waitFor();
  await button("Обзор", nav).click();
  await page.setViewportSize({ width: 880, height: 620 });
  await screenshot("compact");
  await button("Подключить ТВ").click();
  await screenshot("connect");
  await page.getByLabel("IP-адрес").fill("192.168.1.15");
  await button("Подключить").click();
  await button("Модернизация").click();
  await button("Создать копию и применить").waitFor();
  assert.ok(await page.getByRole("checkbox").isChecked());
  for (const name of [
    "Система",
    "Диагностика",
    "Мониторинг",
    "Оптимизация",
    "Приложения",
    "Лаунчер",
    "Прошивка",
    "Резервные копии",
    "Восстановление",
    "ADB-терминал",
    "Журналы",
  ]) {
    await button(name, nav).click();
    await page.locator('[aria-busy="false"]').waitFor();
    await checkWidth();
    if (name === "Прошивка") {
      await button("Проверить Fastboot").click();
      await page.getByText("TEST_FASTBOOT").waitFor();
      await page.getByText("test fastboot warning").waitFor();
    }
    if (name === "Резервные копии") {
      await page.getByText("test backup warning").waitFor();
      const options = page.getByRole("checkbox");
      assert.equal(await options.count(), 3);
      for (const check of await options.all()) assert.equal(await check.isChecked(), false);
      await page.getByLabel(/Добавить медиафайлы/).check();
      await page.getByLabel(/Скопировать доступные/).check();
      await button("Создать копию").click();
      await page.getByText("test backup result").waitFor();
      assert.deepEqual(await page.evaluate(() => window.backupArgs), {
        op: "backup",
        serial: "192.168.1.15:5555",
        apks: false,
        media: true,
        partitions: true,
      });
    }
    if (name === "Приложения") {
      await page.getByText("test.app", { exact: false }).first().click();
      await button("Удалить").click();
      await button("Отмена").click();
    }
    if (name === "Оптимизация") {
      await button("Сформировать план").click();
      await button("Создать копию и применить").click();
      await button("Отмена").click();
    }
    if (name === "ADB-терминал") {
      await page.getByLabel("Команда").fill("id");
      await button("Выполнить").click();
      await button("Отмена").click();
    }
  }
  assert.equal(await page.getByRole("alert").count(), 0);
  const calls = await page.evaluate(() => window.calls);
  for (const op of ["apply", "uninstall", "shell"]) assert.ok(!calls.includes(op));
  assert.deepEqual(failures, []);
  console.log("OK · navigation, device selection, all sections, cancellation, no external requests");
} finally {
  await browser.close();
}
