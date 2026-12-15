import { Page } from "@playwright/test";
import { test, expect } from "./izanami-test";

test.use({
  headless: true,
});

async function createTenant(page: Page, tenant: string) {
  await page.getByRole("button", { name: "Create new tenant" }).click();

  await page.getByLabel("Tenant name").fill(tenant);
  await page.getByRole("button", { name: "Save" }).click();
  await page.waitForURL(`/tenants/${tenant}`);
}

test.describe("Home screen should", () => {
  test("allow tenant creation", async ({ page, tenantName }) => {
    await page.goto("/home");
    await createTenant(page, tenantName);
    await expect(page).toHaveURL(`/tenants/${tenantName}`);
  });

  test("list existing tenants", async ({ page, tenantName }) => {
    const tenants = [`${tenantName}-1`, `${tenantName}-2`, `${tenantName}-3`];

    for (const tenant of tenants) {
      await page.goto("/home");
      await createTenant(page, tenant);
    }
    await page.goto("/home");

    for (const tenant of tenants) {
      await expect(
        page.getByRole("link", {
          name: tenant,
        }),
      ).toBeVisible();
    }
  });

  test("allow to access tenant", async ({ page, tenantName }) => {
    await page.goto("/home");
    await createTenant(page, tenantName);
    await page.goto("/home");
    await page
      .getByRole("link", {
        name: tenantName,
      })
      .click();
    await expect(page).toHaveURL(`/tenants/${tenantName}`);
  });
});

test("Tenant load error should be handled gracefully", async ({ page }) => {
  await page.route("*/**/api/admin/tenants", async (route) => {
    const json = [{ message: "Failed to fetch tenants" }];
    await route.fulfill({ json, status: 500 });
  });

  await page.goto("/home");

  await page.getByText(`Failed to fetch tenants`).click();
});

test("tenant forms and error notifications follow the theme", async ({ page, context }) => {
  await context.addCookies([{ name: "token", value: "test", url: "http://localhost:3000" }]);
  await page.addInitScript(() => localStorage.setItem("izanami-dark-light-mode", "dark"));
  await page.route("**/api/**", async (route) => {
    const path = new URL(route.request().url()).pathname;
    switch (path) {
      case "/api/admin/integrations":
        await route.fulfill({ json: {} });
        break;
      case "/api/admin/exposition":
        await route.fulfill({ json: { url: "http://localhost:3000", clientUrlByContexts: {} } });
        break;
      case "/api/admin/users/rights":
        await route.fulfill({ json: { username: "test", admin: true, rights: { tenants: {} } } });
        break;
      case "/api/admin/configuration":
        await route.fulfill({ json: { version: "test", anonymousReporting: true } });
        break;
      case "/api/admin/tenants":
        await route.fulfill({ json: [] });
        break;
      case "/api/admin/tenants/missing":
        await route.fulfill({ status: 404, json: { message: "Tenant not found" } });
        break;
      default:
        await route.fulfill({ status: 500, json: { message: `Unexpected API request: ${path}` } });
    }
  });

  await page.goto("/login");
  await page.getByRole("button", { name: "Login" }).click();
  await expect(page.getByText("Both login and password must be specified")).toHaveCSS(
    "color",
    "rgb(213, 68, 63)",
  );

  await page.goto("/home");
  const tenantSelect = page.getByRole("combobox").first();
  await tenantSelect.fill("example");
  await expect(tenantSelect).toHaveCSS("color", "rgb(230, 230, 230)");
  await tenantSelect.press("Escape");
  await page.getByRole("button", { name: "Create new tenant" }).click();
  const name = page.getByLabel("Tenant name");
  const description = page.getByLabel("Description");
  await name.fill("example");
  await description.fill("Example description");
  await expect(name).toHaveCSS("color", "rgb(230, 230, 230)");
  await expect(description).toHaveCSS("color", "rgb(230, 230, 230)");

  await page.locator("#lightMode").click();
  await expect(name).toHaveCSS("color", "rgb(79, 78, 78)");
  await expect(description).toHaveCSS("color", "rgb(79, 78, 78)");
  await expect(tenantSelect).toHaveCSS("color", "rgb(79, 78, 78)");

  await page.goto("/tenants/missing");
  const notification = page.getByRole("status").filter({ hasText: "Tenant not found" });
  await expect(notification).toBeVisible();
  await expect(notification).toHaveCSS("color", "rgb(213, 68, 63)");
  await expect(page.getByText("Error while fetching tenant")).toHaveCSS(
    "color",
    "rgb(213, 68, 63)",
  );
  await expect(page.locator(".toast-notification--error .toast-notification__icon")).toHaveCSS(
    "color",
    "rgb(213, 68, 63)",
  );
  await page.locator("#lightMode").click();
  await expect(notification).toHaveCSS("color", "rgb(213, 68, 63)");
});
