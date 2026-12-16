import { test, expect } from "./izanami-test";

test.use({
  headless: true,
});

test("Invitation switches match the application colors", async ({ page }) => {
  await page.goto("/home");
  await page.getByRole("link", { name: "Users" }).click();
  await page.getByRole("button", { name: "Invite new user" }).click();

  const switches = page.locator(".mrf-content_switch");
  await expect(switches).toHaveCount(2);
  for (const index of [0, 1]) {
    const control = switches.nth(index);
    await expect(control).toHaveCSS("background-color", "rgb(230, 230, 230)");
    await expect(control).toHaveCSS("border-color", "rgb(55, 55, 53)");
    expect(
      await control.evaluate((element) => getComputedStyle(element, "::before").backgroundColor),
    ).toBe("rgb(230, 230, 230)");
  }

  await switches.nth(1).click();
  await expect(switches.nth(1)).toHaveCSS("background-color", "rgb(220, 95, 159)");
  expect(
    await switches
      .nth(1)
      .evaluate((element) => getComputedStyle(element, "::before").backgroundColor),
  ).toBe("rgb(255, 255, 255)");
  await switches.nth(0).click();
  await expect(switches.nth(0)).toHaveCSS("background-color", "rgb(220, 95, 159)");
  await switches.nth(0).click();
  await expect(switches.nth(0)).toHaveCSS("background-color", "rgb(230, 230, 230)");
});

test("User invitation flow should work", async ({ page, browser, context, browserName }) => {
  await page.goto("/home");

  await page.getByRole("link", { name: "Users" }).click();
  await page.getByRole("button", { name: "Invite new user" }).click();
  await page.getByLabel("Email to invite").fill(`benjamin.cavy.${browserName}@gmail.com`);
  await page.getByRole("checkbox").nth(0).check(); // FIXME when react forms will pass labels
  await page.getByRole("button", { name: "Send invitation" }).click();

  let url = "";
  if (browserName === "chromium") {
    await context.grantPermissions(["clipboard-read", "clipboard-write"]);
    await page.getByRole("button", { name: "Copy" }).click();
    url = await page.evaluate("navigator.clipboard.readText()");
  } else {
    const locator = page.locator("input#secret");
    await expect(locator).toHaveValue(/.+/);
    url = await page.inputValue("input#secret");
  }

  const page1 = await (await browser.newContext()).newPage();

  await page1.goto(url);
  await page1.getByLabel("Username").fill(`foobar${browserName}`);
  await page1.getByLabel("Password*", { exact: true }).fill(`foobarbar${browserName}`);
  await page1.getByLabel("Confirm password").fill("foobarbar");
  await page1.getByRole("button", { name: "Create user" }).click();

  await page1.goto("/login");
  await page1.getByLabel("Username").fill(`foobar${browserName}`);
  await page1.getByLabel("Password").fill(`foobarbar${browserName}`);
  await page1.getByRole("button", { name: "Login" }).click();
});
