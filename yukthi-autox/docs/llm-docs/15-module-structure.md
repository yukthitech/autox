# AutoX Module Structure & UI Drivers

Current Maven layout (AutoX **4.0.0**) and how Playwright / Selenium UI modules fit together.

**Related:** [01-getting-started.md](01-getting-started.md), [08-ui-automation.md](08-ui-automation.md), [reference/plugins.md](reference/plugins.md)

---

## Reactor modules

Parent: `yukthi-autox-parent` (`com.yukthitech:yukthi-autox-parent`).

```text
yukthi-autox-parent
├── yukthi-autox-common          # Core runtime, expressions, shared types
├── yukthi-autox-lang            # Language / control-flow steps
├── yukthi-autox-sql             # RDBMS plugin + steps
├── yukthi-autox-mongo           # MongoDB plugin + steps
├── yukthi-autox-rest            # REST plugin + steps
├── yukthi-autox-ui-playwright   # Playwright UI plugin + ui-* steps (default in all)
├── yukthi-autox-ui-selenium     # Selenium UI plugin + ui-* steps (opt-in)
├── yukthi-autox-webutils        # Webutils helpers
├── yukthi-autox-mail            # Email plugin + steps
├── yukthi-autox-ssh             # SSH plugin + steps
├── yukthi-autox-mock            # HTTP mock server
├── yukthi-autox-all             # Batteries-included POM (includes Playwright, not Selenium)
└── yukthi-autox                 # ArtifactId: yukthi-automation (launcher / core jar)
```

```mermaid
flowchart TB
  parent[yukthi-autox-parent]
  common[yukthi-autox-common]
  lang[yukthi-autox-lang]
  rest[yukthi-autox-rest]
  pw[yukthi-autox-ui-playwright]
  sel[yukthi-autox-ui-selenium]
  all[yukthi-autox-all]
  auto[yukthi-automation]

  parent --> common
  parent --> lang
  parent --> rest
  parent --> pw
  parent --> sel
  parent --> all
  parent --> auto

  lang --> common
  rest --> common
  pw --> common
  sel --> common
  all --> lang
  all --> rest
  all --> pw
  auto --> common
  auto --> lang
```

| Artifact | Purpose |
|----------|---------|
| **yukthi-automation** | Core launcher jar (`AutomationLauncher`). Depends on `yukthi-autox-common` and **`yukthi-autox-lang`**; use with `yukthi-autox-all` or selected feature modules. |
| **yukthi-autox-all** | Recommended consumer dependency (`type=pom`). Includes Playwright UI + lang/sql/mongo/rest/mail/ssh/mock/webutils. |
| **yukthi-autox-common** | Core runtime, expressions, shared types (transitive for feature modules). |
| **yukthi-autox-lang** | Language / control-flow steps (`if`, `for`, `try`, …). |
| **yukthi-autox-rest** | REST API plugin and steps (`<rest-plugin>`). |
| **yukthi-autox-sql** | RDBMS / SQL plugin and steps (`<db-plugin>`). |
| **yukthi-autox-mongo** | MongoDB plugin and steps (`<mongo-plugin>`). |
| **yukthi-autox-ui-playwright** | Default UI stack: `<playwright-plugin>`, Playwright-backed `ui-*` steps. |
| **yukthi-autox-ui-selenium** | Opt-in UI stack: `<selenium-plugin>`, Selenium-backed `ui-*` steps. |
| **yukthi-autox-mail** | Email plugin and steps. |
| **yukthi-autox-ssh** | SSH plugin and steps. |
| **yukthi-autox-mock** | HTTP mock server steps. |
| **yukthi-autox-webutils** | Shared web helpers. |

---

## Choosing a UI driver

| Goal | Dependency | Plugin XML |
|------|------------|------------|
| Default / new projects | `yukthi-autox-all` (or `…-ui-playwright`) | `<playwright-plugin>` |
| Selenium only | `yukthi-autox-ui-selenium` (exclude Playwright) | `<selenium-plugin>` |

**Classpath rule:** only one of `yukthi-autox-ui-playwright` or `yukthi-autox-ui-selenium` may be present. Both register the same `@Executable` names (`uiClick`, …); the runtime fails if both are found.

Test XML locators (`id:`, `xpath:`, `css:`, …) and shared step tags (`ui-click`, `ui-fill-form`, …) stay the same across drivers.

---

## Playwright plugin (default)

```xml
<playwright-plugin action-timeout-millis="3000">
    <base-url>#{base.url}</base-url>
    <wrap:drivers>
        <driver name="autoxChrome" browser-type="chromium" default="true" headless="false"/>
    </wrap:drivers>
</playwright-plugin>
```

- Java type: `com.yukthitech.autox.plugin.ui.PlaywrightPlugin`
- Browser types: `chromium`, `firefox`, `webkit`
- Plugin: `action-timeout-millis` (default `3000`); process pool `-Dautox.playwright.browserPoolSize` (default `1`)
- Optional driver fields: `channel`, `download-folder`, `extra-arguments`, `slow-mo`, `default-page` (`user-data-dir` is not supported)
- CLI: `-wd` / `--webdriver` selects a named driver
- Shared warm browsers + isolated `UiWorkspace` (context) per plugin session/driver — safe for concurrent AutoxSessions in one JVM; raise `browserPoolSize` when many sessions need simultaneous UI work ([08-ui-automation.md](08-ui-automation.md#concurrent-ui-sessions))

### Playwright-only steps

| Step | Description |
|------|-------------|
| `s:ui-log-html-snapshot` | MHTML snapshot via CDP (typically Chromium) |
| `s:ui-capture-tracing` | Playwright tracing zip for nested steps |
| `s:ui-start-network-capture` / `s:ui-end-network-capture` | xhr/fetch capture zip (per-call JSON + body files) between start and end |

### Playwright-only Java API

| API | Description |
|-----|-------------|
| `PlaywrightPluginSession.ui()` | `UiWorkspace` for the default driver |
| `PlaywrightPluginSession.extractHtmlSkeleton()` | Compact HTML skeleton of the active page (nested iframes + open shadow DOM) for LLM DOM / locator analysis |
| `PlaywrightPluginSession.startNetworkMonitor()` | Context network monitor (`NetworkMonitor`) for request/response / API call analysis |
| `PlaywrightPluginSession.startNetworkCapture()` | Context network capture (`NetworkCapture`); `finish()` writes a temp zip of JSON + body files |
| `PlaywrightPluginSession.waitForSmartNetworkIdle(timeoutMillis, recordTimeoutMillis, ignoredPollingApiPatterns)` | Poll-based wait for non-polling `xhr`/`fetch` idle; ignore known poll URLs (Java regex `Set`); returns `Set<String>` of new poll URLs that started after `recordTimeoutMillis` |
| `PlaywrightPluginSession.startTracing()` | Playwright tracing handle (`TraceCapture`); `stop()` writes a temp zip for the consumer |

Details and examples: [08-ui-automation.md](08-ui-automation.md).

---

## Selenium plugin (opt-in)

```xml
<selenium-plugin maxSessions="3">
    <base-url>#{base.url}</base-url>
    <wrap:drivers>
        <driver name="autoxChrome" class-name="com.yukthitech.autox.config.selenium.AutoxChromeDriver">
            <system-property name="webdriver.chrome.driver">./drivers/chromedriver.exe</system-property>
            <profile-option name="chrome.binary">./drivers/chrome.exe</profile-option>
            <extraArguments>--remote-allow-origins=*</extraArguments>
        </driver>
    </wrap:drivers>
</selenium-plugin>
```

- Java type: `com.yukthitech.autox.plugin.ui.SeleniumPlugin`
- Requires local browser driver binaries
- Does **not** provide `ui-log-html-snapshot`, `ui-capture-tracing`, or `ui-start-network-capture` / `ui-end-network-capture`

---

## Compatibility notes (Playwright)

- Same `type:value` locators and most `ui-*` / `record-video` steps as Selenium.
- Dialogs are handled via Playwright’s dialog queue (alerts may auto-accept so the click is not blocked).
- Invisible fields may be filled via JS when Playwright’s fill API requires visibility.
- Behavioral differences can still appear for multi-window, frames, downloads, and wait timing — regression-test those paths when switching drivers.

---

## Consumer checklist

1. Depend on `yukthi-autox-all` **4.0.0** (`type=pom`) unless you need a custom module set.
2. Configure `<playwright-plugin>` for UI (not `<selenium-plugin>`, unless you opted into Selenium).
3. Keep suite cleanup with `<s:ui-quit-session/>`.
4. Use Playwright-only steps when you need MHTML, report-attached tracing, or network capture; use `waitForSmartNetworkIdle()` / `startNetworkMonitor()` / `startNetworkCapture()` / `startTracing()` for Java-owned network wait, capture, or temp-file tracing.
5. Never combine both UI modules on the classpath.
