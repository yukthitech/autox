# UI Automation (Playwright)

UI tests use `s:ui-*` steps with the **`playwright-plugin`** configured in `app-configuration.xml`.

`yukthi-autox-all` includes Playwright by default. Locator syntax and most step names match the earlier Selenium UI API so existing suites stay readable; configure `<playwright-plugin>` instead of `<selenium-plugin>`.

## Prerequisites

```xml
<playwright-plugin action-timeout-millis="3000">
    <base-url>#{base.url}</base-url>
    <wrap:drivers>
        <driver name="autoxChrome" browser-type="chromium" default="true" headless="false"/>
    </wrap:drivers>
</playwright-plugin>
```

Plugin attributes:

| Attribute | Description |
|-----------|-------------|
| `action-timeout-millis` | Cap for Playwright actions (click, fill, …). Default `3000`. Must be `> 0` |
| `base-url` | Required; prepended to relative `ui-goto-page` URIs |

Driver attributes:

| Attribute | Description |
|-----------|-------------|
| `name` | Driver id used by steps (`driver-name`) |
| `browser-type` | `chromium` (default), `firefox`, or `webkit` |
| `default` | Use as the default driver when unset |
| `headless` | Launch headless (default `false`) |
| `channel` | Chromium channel (`chrome`, `msedge`, …) |
| `download-folder` | Expected download directory |
| `extra-arguments` | Comma-separated browser args |
| `slow-mo` | Slow down actions by N milliseconds |

Browsers are pooled process-wide (`-Dautox.playwright.browserPoolSize`, default `1`) and reused across sessions. Each driver session opens an isolated browser context (`UiWorkspace`) and closes only that context. `user-data-dir` is **not** supported.

No external chromedriver binary is required. Optional CLI: `-wd` / `--webdriver` to select a named driver.

**Do not** put both `yukthi-autox-ui-playwright` and `yukthi-autox-ui-selenium` on the classpath. For Selenium instead, see [15-module-structure.md](15-module-structure.md).

## Browser pool warmup (embed hosts)

Long-lived hosts that scrape on demand should **warm the browser pool at process startup** so the first request does not pay Playwright/browser launch cost (~tens of seconds). Warmup launches pooled browsers only; it does **not** open a `UiWorkspace` / context.

```java
import com.yukthitech.autox.AutoxCliArguments;
import com.yukthitech.autox.common.ContentStream;
import com.yukthitech.autox.config.ApplicationConfiguration;
import com.yukthitech.autox.plugin.ui.PlaywrightPlugin;
import com.yukthitech.autox.plugin.ui.PlaywrightPluginArgs;

// optional: size the pool for expected concurrency before warmup
System.setProperty("autox.playwright.browserPoolSize", "4");

AutoxCliArguments cli = new AutoxCliArguments();
cli.setPropertiesFile("./config/app.properties");

ApplicationConfiguration appConfig = ApplicationConfiguration.loadApplicationConfiguration(
		ContentStream.fromFile(new File("./config/app-configuration.xml")),
		cli);

PlaywrightPlugin playwrightPlugin = appConfig.getPlugin(PlaywrightPlugin.class);
playwrightPlugin.initialize(new PlaywrightPluginArgs()); // selects default / -wd driver
playwrightPlugin.warmup(); // blocks until the active driver's pool is launched

// then accept scrape traffic; each request opens/closes a session (context only)
```

Notes:

- `PlaywrightPlugin.initialize(...)` also warms the active driver, so CLI/suite runs get incidental warmup on first plugin init.
- Embed hosts should still call `warmup()` (or `PlaywrightManager.getInstance().warmup(driverConfig)`) explicitly during startup **before** opening the request listener.
- Set `-Dautox.playwright.browserPoolSize` before warmup so the full pool is created once.
- Session/`UiWorkspace` close drops only the context; pooled browsers stay up until JVM exit (or `PlaywrightManager.shutdown()`).

## Concurrent UI sessions

When several `AutoxSession` / `AutomationLauncher` executions run UI work in the **same JVM**:

| Setting | Guidance |
|---------|----------|
| `-Dautox.playwright.browserPoolSize` | Default `1` shares one warm browser (contexts stay isolated). Increase toward the number of concurrent UI-heavy sessions if launch/queue latency shows up |
| `action-timeout-millis` | Still applies per action on each session |
| Suite cleanup | Keep `<s:ui-quit-session/>` — closes the session’s `UiWorkspace` (context), not the pooled browser |
| Shared app under test | Prefer a static / read-only UI fixture. Avoid concurrent sessions that also mutate the same DB via global `<setup>` |

For a DB-free concurrent UI suite pattern, see [10-running-tests.md](10-running-tests.md#2-multiple-executions-in-one-jvm-concurrent-autoxsessions) and [16-local-process-session.md](16-local-process-session.md#multi-session-in-one-jvm).

## Locator format

Locators use `type:value` syntax:

```
id: button
xpath: //input[@name='statusFld']
css: div>a
class: errElem
name: saveButton
tag: button
```

See [reference/ui-locators.md](reference/ui-locators.md) for all types. Prefer the types above; `js:` is not supported by the Playwright plugin.

## Navigate and click

```xml
<testCase name="button_Click">
    <description>Validates button click action</description>
    <wrap:steps>
        <s:ui-goto-page uri="/index.html"/>
        <s:ui-click locator="id: button"/>
        <s:ui-get-value locator="xpath: //input[@name='statusFld']" name="fldValue"/>
    </wrap:steps>
    <wrap:validations>
        <s:ui-assert-value locator="xpath: //input[@name='statusFld']" value="button Clicked"/>
        <s:assert-equals actual="attr: fldValue" expected="button Clicked"/>
    </wrap:validations>
</testCase>
```

`uri` is relative to `base-url` in the playwright plugin config.

## Visibility and waits

```xml
<s:ui-is-visible locator="id: testLayer" name="visibFlag"/>
<s:ui-click locator="id: clickButton1" postVisibilityLocator="id: clickButton1Res"/>
<s:ui-assert-visibility locator="id: clickButton1Res"/>
<s:sleep time="1000"/>
```

### Wait for any of several locators (and reuse the winner)

When the same field may appear under different locators (e.g. per user role), wait for **any** candidate and store the first match with `locator-attr`. Later steps use that attribute as the locator:

```xml
<s:ui-wait-for locator-attr="nameFieldLocator">
    <locator>id: adminName</locator>
    <locator>id: userName</locator>
    <locator>css: input[name='displayName']</locator>
</s:ui-wait-for>

<!-- attr holds the first locator that became visible, e.g. "id: userName" -->
<s:ui-set-value locator="attr: nameFieldLocator" value="Jane"/>
<s:ui-assert-value locator="attr: nameFieldLocator" value="Jane"/>
```

- Locators are checked in order each poll; the **first** that is visible (or hidden/absent when `hidden="true"`) is written to the attribute.
- Omit `locator-attr` if you only need the wait and do not care which candidate matched.

## Form filling

**Prefer `<s:ui-fill-form>`** to fill entire forms in one step. This keeps test cases compact and easy to read compared to many individual `ui-set-value` / `ui-click` calls.

```xml
<s:ui-goto-page uri="/form.html"/>
<s:ui-fill-form locator="id:sampleForm">
    <data>
        {
            "name": "kranthi",
            "id:genderDropDown": "male",
            "address": "line1\nline2",
            "color": ["red", "green", "blue"],
            "c:srchDropDown:vehicle": "Boat",
            "c:srchDropDown:ranking": "Nine"
        }
    </data>
</s:ui-fill-form>
<s:ui-assert-value locator="xpath: //input[@name='name']" value="kranthi"/>
```

Field keys can be:

- Element **names** (`"name"`, `"address"`)
- Standard **locators** (`"id:genderDropDown"`)
- **Custom UI locators** (`"c:srchDropDown:vehicle"`) — for application-specific widgets; see [06-expressions.md](06-expressions.md#custom-ui-locators)

Array values populate multi-select fields. Use `\n` in strings for multi-line text areas.

For a single non-standard widget outside a form fill, `s:ui-set-value` with a custom locator is fine:

```xml
<s:ui-set-value locator="c:srchDropDown : vehicle" value="Rocket"/>
```

## Set and get values

```xml
<s:ui-set-value locator="id: hiddenFld" value="newValue"/>
<s:ui-get-value locator="xpath: //input[@name='statusFld']" name="fldValue"/>
```

## Alerts and dialogs

Playwright queues dialogs. Alerts may be accepted as they appear so the triggering action is not blocked; confirm/prompt stay pending until you handle them.

```xml
<s:ui-click locator="id: alertBut"/>
<s:ui-handle-alert expectedMessage="Test Alert Message!!!"/>

<s:ui-click locator="id: confirmBut"/>
<s:ui-handle-confirm expectedMessage="Choose your button..." accept="true"/>

<s:ui-click locator="id: promptBut"/>
<s:ui-handle-prompt expectedMessage="Provide a value..." accept="true" text="Kranthi"/>
```

## Windows and tabs

```xml
<s:ui-open-window url="/index.html" name="Index"/>
<s:ui-switch-window locator="Index"/>
<s:ui-close-window name="Index"/>
<s:ui-switch-window/>
```

## Frames / iframes (step context)

UI steps run in the session’s **current frame** (main frame by default). Switch before acting inside an iframe:

```xml
<s:ui-switch-frame locator="id: childFrame"/>
<s:ui-click locator="id: frameSave"/>
<s:ui-switch-frame default-content="true"/>
```

`locator` may be frame name, iframe `id`, or a UI locator of the `<iframe>` element. `index` selects among child frames of the current frame. `default-content="true"` returns to the page main frame.

## HTML skeleton extraction (Java API)

`PlaywrightPluginSession.extractHtmlSkeleton()` returns a **compact HTML string** of the active page’s **main frame**, including nested same-origin iframes and open shadow DOM. Intended for LLM / agent DOM analysis and locator suggestion — not a full page dump (use `captureHtmlSnapshot()` / `s:ui-log-html-snapshot` for MHTML).

There is **no XML step**; call from Java (execution thread or interactive `IPluginSessionHandle.execute`).

```java
PlaywrightPluginSession ui = AutomationContext.getInstance()
		.getExecutionContextManager()
		.getPluginSession(PlaywrightPlugin.class);

String skeleton = ui.extractHtmlSkeleton();
// or: ui.extractHtmlSkeleton(driverName);
```

In-process host:

```java
String skeleton = session.getPluginSession(PlaywrightPlugin.class)
		.execute(PlaywrightPluginSession::extractHtmlSkeleton);
```

### What is kept / dropped

| Kept | Dropped / omitted |
|------|-------------------|
| Element tags under `document.body` | `script`, `style`, `noscript`, `svg`/`path`, `meta`, `link` |
| Attrs: `id`, `name`, `class`, `type`, `placeholder`, `aria-label`, `role`, `data-testid` (value length &lt; 100) | Other attributes |
| Trimmed text nodes with length 1–49 | Empty text; text length ≥ 50 |
| Open shadow-root children (inlined as normal children of the host) | Closed shadow trees |
| Nested iframe skeletons (see below) | — |

Failed frame evaluate yields `<!-- Frame evaluation failed -->` for that frame.

### How iframes appear in the skeleton

Extraction is **bottom-up**: each child frame is serialized first, then keyed into the parent by iframe **`id` || `name` || `src`**. In the parent skeleton, that HTML is injected as the **children** of the matching `<iframe>` element (not as a sibling).

Same-origin / matched iframe (simplified):

```html
<body>
  <main id="mainContent">
    <iframe id="childFrame" name="childFrame">
      <body>
        <div id="framePanel" role="region" aria-label="Frame panel">
          <input id="frameInput" name="frameName" type="text" placeholder="Enter name" data-testid="frame-input"/>
          <button id="frameSave" type="button">Save Frame</button>
        </div>
      </body>
    </iframe>
  </main>
</body>
```

Notes:

- Nested `<body>...</body>` inside `<iframe>` is normal for this skeleton format (each frame’s `document.body` is serialized independently, then stitched in).
- Nested iframes recurse the same way (outer → middle → inner content).
- If the iframe cannot be matched (no id/name/src key, detached, or cross-origin / inaccessible):

```html
<iframe id="ads" src="https://other.example/">
  <!-- Cross-origin or unmatched iframe content -->
</iframe>
```

- `extractHtmlSkeleton` always starts at the **page main frame**; it does **not** depend on `ui-switch-frame` / `currentFrame`. Frame switching only affects subsequent UI steps, not this dump.

See also [16-local-process-session.md](16-local-process-session.md).

## Screenshots, MHTML, video, and tracing

```xml
<!-- PNG screenshot in the execution log -->
<s:ui-log-screen-shot name="test.png"/>

<!-- MHTML page snapshot (CDP; best on Chromium). Playwright-only. -->
<s:ui-log-html-snapshot name="page-snapshot.mhtml"/>

<!-- Screen recording of nested steps -->
<s:record-video name="form-filling">
    <s:ui-goto-page uri="/form.html"/>
    <s:ui-fill-form locator="id:sampleForm">
        <data>{"name": "kranthi"}</data>
    </s:ui-fill-form>
</s:record-video>

<!-- Playwright tracing zip (screenshots + DOM snapshots + sources). Playwright-only. -->
<s:ui-capture-tracing name="filledForm-1.zip">
    <s:ui-goto-page uri="/form.html"/>
    <s:ui-fill-form locator="id:sampleForm">
        <data>{"name": "kranthi", "id:genderDropDown": "male"}</data>
    </s:ui-fill-form>
</s:ui-capture-tracing>

<!-- xhr/fetch network capture zip (per-call JSON + external body files). Playwright-only. -->
<s:ui-start-network-capture file-name="filledForm-apis.zip"/>
    <s:ui-goto-page uri="/form.html"/>
    <s:ui-fill-form locator="id:sampleForm">
        <data>{"name": "kranthi", "id:genderDropDown": "male"}</data>
    </s:ui-fill-form>
<s:ui-end-network-capture/>
```


Open a tracing zip with the [Playwright Trace Viewer](https://playwright.dev/docs/trace-viewer).

The network capture zip contains one `NNNNN.json` metadata file per xhr/fetch call plus external `NNNNN-request.body` / `NNNNN-response.body` files when bodies exist. Unfinished calls are written with `apiEnded=false` and `endTime=null`.

### Playwright-only steps

| Step | Purpose |
|------|---------|
| `s:ui-log-html-snapshot` | Save current page as MHTML in the log (`name`, optional `message`, `level`) |
| `s:ui-capture-tracing` | Wrap child steps; write a Playwright `.zip` trace to the log (`name`) |
| `s:ui-start-network-capture` / `s:ui-end-network-capture` | Start/end xhr/fetch capture; write `.zip` to the log (`file-name` on start) |

## Smart wait for network idle (ignore polling APIs)

After clicks or navigations, wait for meaningful API traffic to settle with `PlaywrightPluginSession.waitForSmartNetworkIdle(...)` — not an XML step. This is the supported network-idle wait (plain `waitForNetworkIdle` was removed). Long waiting is poll-based on the caller thread so a shared browser thread is not blocked.

It tracks only `xhr` / `fetch` on the active page’s browser context, ignores known polling URLs, waits until non-polling API traffic is quiet (~500 ms), and discovers unknown polling URLs that start after a record cutoff.

### Parameters

| Parameter | Role |
|-----------|------|
| `timeoutMillis` | Max time to wait for meaningful (non-polling) API idle; must be `> 0` |
| `recordTimeoutMillis` | After this delay, newly started non-ignored APIs are treated as **new polling** candidates; must be `>= 0` and **`< timeoutMillis`** |
| `ignoredPollingApiPatterns` | Immutable `Set<String>` of **Java regex** patterns for known polling APIs; may be `null` or empty. Matched with `Matcher.find()` against the request URL **without query string**. The set is never modified |

### How to specify poll URLs to ignore

Pass valid Java regex patterns (no custom `{var}` rewriting). Escape regex metacharacters in literal path segments when needed. Path variables are expressed with normal regex (e.g. `[^/]+`).

```java
Set<String> knownPolling = Set.of(
		"/heartbeat",                          // substring match via find()
		"/analytics",
		"/api/users/[^/]+/poll",               // path variable = one segment
		"https://telemetry\\.example\\.com/"   // host-specific; escape dots
);
```

URLs that match any pattern are ignored for idle and are **not** returned as new polling APIs.

### What is returned (new polling URLs)

Return type: `Set<String>` — query-stripped URLs of APIs that **started after** `recordTimeoutMillis` and did **not** match `ignoredPollingApiPatterns`.

| Timing | Behavior |
|--------|----------|
| Before `recordTimeoutMillis` | Non-ignored `xhr`/`fetch` count toward idle |
| After `recordTimeoutMillis` | New non-ignored API **starts** are collected into the returned set and are **not** tracked for idle |
| In-flight before the cutoff | Keep counting toward idle until they finish (not added to the return set) |

Empty set means no unknown polling was observed after the record cutoff (or idle was reached with only known polling / meaningful traffic).

```java
PlaywrightPluginSession ui = AutomationContext.getInstance()
		.getExecutionContextManager()
		.getPluginSession(PlaywrightPlugin.class);

// e.g. after a click that loads data while the app keeps polling
Set<String> newPolling = ui.waitForSmartNetworkIdle(
		15_000,   // timeoutMillis
		3_000,    // recordTimeoutMillis — start collecting unknown pollers after 3s
		Set.of("/heartbeat", "/api/notifications/[^/]+/poll"));

// newPolling = URLs (no query) that started after 3s and were not in the ignore set
// feed them into ignoredPollingApiPatterns on later waits if they are confirmed pollers
```

In-process / host embedding: call only from an **execution thread** — see [16-local-process-session.md](16-local-process-session.md).

## Network capture (XML steps)

Prefer **`s:ui-start-network-capture`** / **`s:ui-end-network-capture`** when xhr/fetch calls between those steps should be attached to the AutoX execution log as a zip (`file-name` on start). Nested captures are not supported. Each call is one JSON file plus external raw body files.

Prefer **`startNetworkMonitor()`** (below) when Java code needs live `Request`/`Response` objects without writing a report zip. Prefer **`startNetworkCapture()`** when Java should own the temp zip (`NetworkCapture.finish()`).

## Network monitor (Java API)

For lightweight **in-memory** network capture (APIs during a click/navigation), use `PlaywrightPluginSession.startNetworkMonitor()` — not an XML step. Prefer this over `s:ui-capture-tracing` when you only need live request/response analysis, not a Trace Viewer zip or report-attached capture. For idle waits after an action, prefer `waitForSmartNetworkIdle(...)`.

Listeners are registered on the **browser context** (all pages/tabs of that driver).

```java
PlaywrightPluginSession ui = AutomationContext.getInstance()
		.getExecutionContextManager()
		.getPluginSession(PlaywrightPlugin.class);

try(NetworkMonitor monitor = ui.startNetworkMonitor()) // or startNetworkMonitor(driverName)
{
	// perform UI action (click, navigate, nested steps, etc.)
	ui.waitForSmartNetworkIdle(15_000, 3_000, Set.of());

	System.out.println("requests=" + monitor.getRequestCount()
			+ " responses=" + monitor.getResponseCount()
			+ " inFlight=" + monitor.getInProgressCount()
			+ " failed=" + monitor.getFailedRequestCount());

	for(NetworkMonitor.NetworkCall call : monitor.getApiCalls()) // xhr + fetch only
	{
		System.out.println(call.getMethod() + " " + call.getUrl()
				+ " status=" + call.getStatusCode()
				+ " ok=" + call.isSuccessful());

		// Live Playwright objects — read headers/body while context is alive
		Map<String, String> reqHeaders = call.getRequest().headers();
		if(call.getResponse() != null)
		{
			String body = call.getResponse().text();
		}
	}
} // close() unregisters listeners; does not clear NetworkCall refs
```

| Method | Meaning |
|--------|---------|
| `getInProgressCount()` | Requests not yet finished/failed |
| `getRequestCount()` / `getResponseCount()` | Totals since monitor start |
| `getFailedRequestCount()` | Request failed event, or HTTP status `>= 400` |
| `getApiCalls()` | `xhr` / `fetch` only; each `NetworkCall` has `getRequest()` / `getResponse()` |
| `close()` | Unregister listeners (idempotent) |

**Success** = response status in `200–399`. Inspect live `Request`/`Response` **before** driver reset/quit.

In-process / host embedding: call only from an **execution thread** — see [16-local-process-session.md](16-local-process-session.md).

## Trace capture (Java API)

For a **consumer-owned** Playwright trace zip (screenshots + DOM snapshots + sources), use `PlaywrightPluginSession.startTracing()` — not an XML step.

- Prefer **`s:ui-capture-tracing`** when the zip should be attached to the AutoX execution log by name.
- Prefer **`startTracing()`** when Java code should get a temp `.zip` (`TraceCapture.stop()` / `getTraceFile()`) and decide what to do with it (host process, upload, Trace Viewer, etc.).

Only **one** active Playwright trace per browser context — do not overlap `startTracing()` with another `startTracing()` or `s:ui-capture-tracing` on the same driver.

```java
PlaywrightPluginSession ui = AutomationContext.getInstance()
		.getExecutionContextManager()
		.getPluginSession(PlaywrightPlugin.class);

TraceCapture capture = ui.startTracing(); // or startTracing(driverName)
try
{
	// perform UI work while tracing is active
}
finally
{
	File zip = capture.stop(); // temp file: autox-trace-*.zip
	// use zip / capture.getTraceFile() as needed
}
```

| Method | Meaning |
|--------|---------|
| `stop()` | Idempotent; writes temp `.zip`, returns `File` |
| `getTraceFile()` | Same file after successful `stop()`; `null` before stop |

Open the zip with the [Playwright Trace Viewer](https://playwright.dev/docs/trace-viewer). Call from an **execution thread** when used in-process — see [16-local-process-session.md](16-local-process-session.md).

## Download

```xml
<s:ui-click-and-download locator="id: downloadLink" pathName="filePath"/>
<s:assert-file-exists path="${attr.filePath}"/>
```

## JavaScript execution

Use `s:ui-execute-js` to run JavaScript in the current browser page/frame. Use a `return` statement when you need the result on the context via `result-attribute`.

```xml
<s:ui-execute-js>
    <script>
        document.getElementById("changeByJs").click()
    </script>
</s:ui-execute-js>
```

### In-browser AJAX / fetch calls

There is no dedicated AJAX step. To invoke an API **from inside the browser** (same cookies, auth, CSRF tokens, and origin as the open page), run `fetch`, `XMLHttpRequest`, or `$.ajax` via `s:ui-execute-js`.

Returned Promises are awaited, so you can `return fetch(...).then(...)` and store the resolved value with `result-attribute`. Prefer relative URLs so the call stays on the same origin as the open page.

**GET example:**

```xml
<s:ui-execute-js result-attribute="apiResponse">
    <script>
        return fetch('/api/users/1', {
            method: 'GET',
            headers: { 'Accept': 'application/json' }
        })
        .then(function(res) {
            return res.json().then(function(body) {
                return {
                    status: res.status,
                    body: body
                };
            });
        });
    </script>
</s:ui-execute-js>

<s:assert-equals actual="${attr.apiResponse.status}" expected="200"/>
```

**POST example:**

```xml
<s:ui-execute-js result-attribute="saveResult">
    <script>
        return fetch('/api/users', {
            method: 'POST',
            headers: {
                'Content-Type': 'application/json',
                'Accept': 'application/json'
            },
            body: JSON.stringify({ name: 'Kranthi', role: 'admin' })
        })
        .then(function(res) { return res.json(); });
    </script>
</s:ui-execute-js>
```

If the page already loads jQuery:

```xml
<s:ui-execute-js result-attribute="ajaxResult">
    <script>
        return $.ajax({
            url: '/api/users/1',
            method: 'GET',
            dataType: 'json'
        });
    </script>
</s:ui-execute-js>
```

Use this approach when the call must share the browser session. For API calls from AutoX itself (outside the browser), use `s:rest-invoke-*` steps instead — see [07-rest-automation.md](07-rest-automation.md).

## Suite cleanup

Always quit the browser session in suite cleanup:

```xml
<cleanup>
    <s:ui-quit-session/>
</cleanup>
```

## Step reference

See [reference/steps-ui.md](reference/steps-ui.md) for all UI steps and [reference/validations-ui.md](reference/validations-ui.md) for assertions.
