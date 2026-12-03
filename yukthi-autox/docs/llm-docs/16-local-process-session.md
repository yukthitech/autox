# Embedding AutoX in a Local Process

Use AutoX as an in-process library (not only via `AutomationLauncher` CLI). A host app starts an `AutoxSession` (or `AutoxDebugSession`), loads XML, runs functions / dynamic steps, and can pause for debug ops, screenshots, and context dumps.

**Related:** [09-functions-and-reuse.md](09-functions-and-reuse.md), [10-running-tests.md](10-running-tests.md), [08-ui-automation.md](08-ui-automation.md)

## When to use this

| Goal | API |
|------|-----|
| Embed host: run functions / steps / UI capture (same browser) | `AutoxSession.startInteractive(...)` |
| Breakpoints, step/resume, paused eval / steps | `AutoxDebugSession` (interactive under the hood) |
| Full suite run + HTML report + `System.exit` | `AutomationLauncher` CLI via `AutoxSession.start(..., eventManager)` ([10-running-tests.md](10-running-tests.md)) |

## Core rules

- **`AutomationContext` is thread-bound** (`ThreadLocal` via `AutomationContext.getInstance()`), not a process-wide singleton. Concurrent `AutoxSession`s are allowed on **different threads** (or dedicated interactive workers). A second `start` on a thread that already has a bound context throws; close (or use another thread) first.
- Always **`close()`** the session (prefer try-with-resources). Closing resets plugins/browsers and clears the thread binding; it does **not** call `System.exit`.
- **Interactive** (`startInteractive`): a dedicated worker keeps a **live executor**; plugin/browser sessions stay checked out until `close()` (not returned to the pool between calls). Host threads may call `runFunction` / `executeSteps` / `getPluginSession` / `execute`; work is serialized onto that worker. The host thread itself is **not** bound to the context — use `session.execute(...)` for execution-scoped work (attributes, etc.) and `getPluginSession(...).execute` for plugin ops. `getAutomationContext()` returns a context reference usable for host-safe lookups (e.g. `getGlobalFunction`), but not for execution-scoped APIs on the host thread.
- **Normal / CLI** (`start(..., eventManager)`): suite executors use the plugin **pool**. Parallel pool workers inherit the parent context via `AutomationContext.inheritContext`. `runFunction`, `executeSteps`, and `getPluginSession` are **not** available (throw `InvalidStateException`).
- Use `session.execute(ctx -> ...)` for execution-bound context access from any host thread, and `getPluginSession(...).execute(ui -> ...)` for Playwright APIs (both marshal onto the interactive worker).

## Multi-session in one JVM

Multiple full executions can run concurrently: each on its **own thread**, each as a separate `AutoxSession` (or `AutomationLauncher.main` which starts one). Within-suite `parallelExecutionEnabled` is a different feature — see [10-running-tests.md](10-running-tests.md#parallel-execution).

| Concern | Rule |
|---------|------|
| Context | One active context **per thread**; many sessions per process on separate threads/workers |
| Work directory | Each session gets a UUID subfolder under the configured work-directory base (base is never wiped) |
| Report folder (`-rf`) | Exclusively locked via `.autox-report.lock`; concurrent sessions need **distinct** paths. Prefer **local disk** — `FileLock` is advisory and unreliable on NFS/SMB |
| Mock / debug ports | Must be **unique** per session; occupied port → start failure |
| Persistence / DB | Same storage backend shares keys across sessions — use distinct backends or key namespaces, or **omit** `<storage-repository-factory>` / `db-plugin` when the suite does not need them |
| Global suite `<setup>` | Loaded once **per session** from that session's suite folder. Concurrent sessions that both run shared-DB DDL (`DROP`/`CREATE`) race — use a DB-free suite folder or idempotent DDL with `ignoreErrors` |
| Playwright browsers | Process-wide pool (`-Dautox.playwright.browserPoolSize`, default `1`); each session opens an isolated context (`UiWorkspace`). Raise the pool when many sessions need concurrent UI work |
| App-scoped factories | Annotated prefix parsers, FreeMarker engine, and `AutomationRegistry` are process/classpath shared — avoid conflicting `init` / `reload` / `reset` while sessions run |
| Event listeners | Prefer `-el` / `--event-listeners` (per session, applied after CLI parse). `-Dautox.eventListeners` still works but is JVM-wide. Same listener class from both sources is registered once. Avoid static “last instance” listeners under concurrency |
| System properties | JVM-wide (including Selenium driver props) — keep identical across concurrent sessions or avoid conflict |
| `System.exit` | Set `AutomationLauncher.systemExitEnabled = false` in embed/tests so one finished run does not kill sibling sessions |

### Example — two concurrent suite runs

```java
AutomationLauncher.systemExitEnabled = false;

CountDownLatch latch = new CountDownLatch(2);
AtomicReference<Throwable> error1 = new AtomicReference<>();
AtomicReference<Throwable> error2 = new AtomicReference<>();

new Thread(() -> {
    try {
        AutomationLauncher.main(new String[] {
            "./src/test/resources/app-configuration-ui-parallel.xml",
            "-tsf", "./src/test/resources/new-test-suites/ui-parallel",
            "-rf", "./output/parallel/1",
            "-prop", "./src/test/resources/app.properties",
            "-ts", "ui-parallel-test-suites",
            "--report-opening-disabled", "true"
        });
    } catch (Throwable ex) {
        error1.set(ex);
    } finally {
        latch.countDown();
    }
}, "Parallel 1").start();

new Thread(() -> {
    try {
        AutomationLauncher.main(new String[] {
            "./src/test/resources/app-configuration-ui-parallel.xml",
            "-tsf", "./src/test/resources/new-test-suites/ui-parallel",
            "-rf", "./output/parallel/2",   // distinct report folder
            "-prop", "./src/test/resources/app.properties",
            "-ts", "ui-parallel-test-suites",
            "--report-opening-disabled", "true"
        });
    } catch (Throwable ex) {
        error2.set(ex);
    } finally {
        latch.countDown();
    }
}, "Parallel 2").start();

latch.await();
// assert error1 / error2 are null; read each folder's test-results.json
```

**UI-only pattern (recommended for concurrent AutoxSession smoke):**

1. Slim app-config with only `<playwright-plugin>` (no DB / mongo / storage) — e.g. `app-configuration-ui-parallel.xml`.
2. Dedicated suite folder with pure UI cases and **no** global SQL `<setup>` — e.g. `new-test-suites/ui-parallel/`.
3. Distinct `-rf` per concurrent thread.
4. Optionally raise `-Dautox.playwright.browserPoolSize` above `1` if sessions contend on a single browser.

Interactive multi-session is the same isolation model: one `startInteractive` per thread/worker, distinct `-rf` when reporting is enabled.

**Log identity (thread name / MDC):** each interactive session’s worker defaults to the shared name `autox-interactive`. Autox does **not** auto-unique it. When several interactive sessions run in one JVM, rename the worker and/or set Log4j `ThreadContext` early via `session.execute` so Autox logs for later `runFunction` / `executeSteps` are distinguishable — see [Accessing context and plugins](#accessing-context-and-plugins).

## Reports (interactive)

- Pass **`-rf` / `--reports-folder`** to enable HTML reporting. On `close()`, AutoX writes `index.html`, `test-results.json`, and step logs under that folder (folder is locked then cleaned at session start, same as CLI).
- Each `runFunction` / `executeSteps` becomes a section under one interactive-run suite in the report.
- **Omit `-rf`** for Log4j-only logging (no report folder lock/delete, no HTML generation). Useful for lightweight embed hosts.
- CLI suite/`-fn` runs still **require** `-rf`.
- Concurrent sessions: distinct `-rf` folders on a **local** filesystem.

## Starting an interactive session

```java
import com.yukthitech.autox.common.ContentStream;
import com.yukthitech.autox.session.AutoxSession;

File appConfig = new File("./src/test/resources/app-configuration.xml");
String[] args = {
    "-rf", "./output/embed-run",             // optional for interactive; enables HTML report on close()
    "-prop", "./src/test/resources/app.properties",
    "-rod", "true",                          // CLI browser-open flag (interactive close does not open browser)
    "-flmt", "./src/test/resources/test-suites" // optional folder limit
};

try (AutoxSession session = AutoxSession.startInteractive(ContentStream.fromFile(appConfig), args))
{
    // optional: rename worker / set MDC for multi-session log identity (see Accessing context)
    // session.execute(ctx -> { Thread.currentThread().setName("autox-embed-1"); return null; });

    // load + run (see below)
    // close() generates report when -rf was set
}
```

`ContentStream` wraps file / string / stream content. For strings and streams, **`sourceName` is required** (used for location / debug attribution):

```java
ContentStream.fromString(xml, "host:checkout-flow.xml");
ContentStream.fromFile(appConfigFile);
```

Pass the same extended CLI args you would after the app-config path on the launcher (optional reports folder, properties, filters, etc.). See [10-running-tests.md](10-running-tests.md).

## Loading XML

Two ways to bring functions / suites into the session:

### 1. Load suite files from disk

```java
session.loadTestSuiteFiles();  // idempotent for this session
```

Uses `<testSuiteFolder>` from app config (and optional `-flmt` limits). Global functions defined in those files become available via `runFunction`.

### 2. Load XML from memory (host-provided)

```java
String xml =
    "<testData xmlns:s=\"http://autox.yukthitech.com/steps\">\n"
  + "  <function name=\"login\">\n"
  + "    <s:log message=\"logging in\"/>\n"
  + "  </function>\n"
  + "</testData>";

session.loadXml(ContentStream.fromString(xml, "host:login-flow.xml"));
```

Parse errors are thrown as `InvalidStateException` with the source name and error lines.

## Invoking functions

```java
// no parameters
Object result = session.runFunction("login");

// with parameters (become param.{name} inside the function)
Map<String, Object> params = new HashMap<>();
params.put("a", 10);
params.put("b", 20);
session.runFunction("sumWithoutReturn", params);

// function that returns (via <s:return>)
Object value = session.runFunction("sessionDynFunc");  // e.g. "ok"
```

Notes:

- Functions must already be loaded (`loadTestSuiteFiles` or `loadXml` / `executeSteps` that registered them).
- Multiple `runFunction` calls **without** `close()` reuse the same plugins and browser sessions.
- Per-invocation execution attributes are **not** automatically shared across calls. Use globals when you need cross-function sharing (`session.getAutomationContext().setGlobalAttribute(name, value)` is host-safe; `session.execute(ctx -> { ctx.setGlobalAttribute(...); return null; })` is also fine).
- If the function ends in an error status, `runFunction` throws `InvalidStateException`.
- Unknown function name → `InvalidArgumentException`.
- Function meta-data (`<description>`, `<return-description>`, `<param-def>`, and custom `<meta-data>`) is ignored at runtime; inspect it on the loaded `Function` (e.g. `getGlobalFunction(name).getDescription()`, `getMetaData()`) when the host needs docs or classification. See [09-functions-and-reuse.md](09-functions-and-reuse.md#function-meta-data).

## Executing dynamic step XML

Mode 2 — no caller source name; locations use a generated `interactive-steps-N.xml`.

### Validate without running (`compileSteps`)

Parses and validates dynamic step XML **without executing** it. Same snippet form as `executeSteps`. Checks step and attribute names, required parameters, and related structure.

Does **not** run steps, and does **not** register functions, custom prefix expressions, or UI locators from the snippet (unlike `executeSteps`).

Use this when the host wants to reject bad XML early (editor / agent / preview) before committing to a run:

```java
session.compileSteps(
    "<s:set expression=\"x\" value=\"int: 1\"/>"
  + "<s:assert-equals actual=\"attr: x\" expected=\"int: 1\"/>");
```

Empty step XML → `InvalidArgumentException`. Invalid step/attribute names or missing required parameters → parse/validation failure from the XML loader.

### Execute (`executeSteps`)

```java
session.executeSteps("<s:log message=\"hello from host\"/>");

session.executeSteps(
    "<s:set expression=\"x\" value=\"int: 1\"/>"
  + "<s:assert-equals actual=\"attr: x\" expected=\"int: 1\"/>");
```

Snippets may also define functions / custom prefixes / UI locators; those are applied (reload) into the session. Example: define a function then call it:

```java
session.executeSteps(
    "<function name=\"sessionDynFunc\">"
  + "<s:return value=\"string: ok\"/>"
  + "</function>");

Assert.assertEquals(session.runFunction("sessionDynFunc"), "ok");
```

Empty step XML or no executable steps (and no reload) → `InvalidArgumentException`. Errored status → `InvalidStateException`.

## Accessing context and plugins

Interactive hosts are **not** bound to `AutomationContext` on the caller thread. Prefer `session.execute` for anything that needs the live executor’s ThreadLocal (execution attributes, plugin stack). Do **not** capture or return `AutomationContext` from `execute` for later use on the host — return extracted values only.

### Read execution attributes from the host

`session.getAutomationContext().getAttribute(...)` on the **host** thread throws `NonExecutionThreadException` (the reference was fetched on the worker, but the attribute call runs on the host). Marshaling keeps the work on the interactive worker:

```java
session.runFunction("checkout");
Object total = session.execute(ctx -> ctx.getAttribute("orderTotal"));
```

### Host-safe vs execution-scoped APIs

| Via host thread | Safe examples | Unsafe on host (use `session.execute`) |
|-----------------|---------------|----------------------------------------|
| `session.getAutomationContext()` | `getGlobalFunction`, `getReportFolder`, `setGlobalAttribute` / `getGlobalAttribute` | `getAttribute`, `setAttribute`, `getAttributeMap`, plugin-session stack APIs |

```java
// Host-safe lookup (no live-executor ThreadLocal required)
Function fn = session.getAutomationContext().getGlobalFunction("login");
session.getAutomationContext().setGlobalAttribute("sharedFlag", true);

// Execution-scoped — must run on the interactive worker
Object attr = session.execute(ctx -> ctx.getAttribute("sumResult"));
```

### Multi-session log identity (thread name + MDC)

Default interactive worker name is `autox-interactive` for every session. Autox does not rename it or set MDC. Configure identity **early** after `startInteractive` so later Autox work on that same long-lived worker inherits the name / ThreadContext:

```java
String sessionLabel = "checkout-1";

try (AutoxSession session = AutoxSession.startInteractive(ContentStream.fromFile(appConfig), args))
{
    session.execute(ctx -> {
        Thread.currentThread().setName("autox-" + sessionLabel);
        org.apache.logging.log4j.ThreadContext.put("autoxSession", sessionLabel);
        return null;
    });

    session.loadXml(...);
    session.runFunction("login");  // Autox logs use renamed worker + MDC
}
// If you put ThreadContext keys, clear them on the worker at close if your host requires it:
// session.execute(ctx -> { ThreadContext.remove("autoxSession"); return null; });
```

### Plugin session handle

```java
// Interactive only — handle marshals onto the live worker:
String mhtml = session.getPluginSession(PlaywrightPlugin.class)
        .execute(ui -> ui.captureHtmlSnapshot());
```

## Screenshots and HTML dump (UI)

Prefer AutoX steps when you only need artifacts in the **execution log**:

```java
session.executeSteps(
    "<s:ui-goto-page uri=\"/index.html\"/>"
  + "<s:ui-log-screen-shot name=\"state.png\"/>"
  + "<s:ui-log-html-snapshot name=\"page.mhtml\"/>");
```

For **raw PNG bytes / MHTML / HTML skeleton** from any host thread, use the interactive plugin-session handle:

```java
byte[] png = session.getPluginSession(PlaywrightPlugin.class)
		.execute(ui -> ui.takeScreenshot());
String mhtml = session.getPluginSession(PlaywrightPlugin.class)
		.execute(ui -> ui.captureHtmlSnapshot());
String skeleton = session.getPluginSession(PlaywrightPlugin.class)
		.execute(PlaywrightPluginSession::extractHtmlSkeleton);

String url = session.getPluginSession(PlaywrightPlugin.class)
		.execute(ui -> ui.ui().url());
```

`extractHtmlSkeleton()` returns a compact DOM string (locator-relevant attrs, open shadow DOM, nested same-origin iframes inlined inside `<iframe>`). Prefer it for LLM locator analysis; use MHTML for a full page archive. Iframe output shape: [08-ui-automation.md](08-ui-automation.md#how-iframes-appear-in-the-skeleton).

Do **not** call Playwright APIs on a raw session object from a foreign thread — keep work inside `IPluginSessionHandle.execute(...)`. Raw Playwright `Page` / `BrowserContext` are not exposed; use `ui(driverName)` / `UiWorkspace` wrappers.

For report-only artifacts without Java, keep using `s:ui-log-screen-shot` / `s:ui-log-html-snapshot` (including via `executeStepsWhilePaused` while debugging).

### Other `PlaywrightPluginSession` APIs (via handle.execute)

| Method | Purpose |
|--------|---------|
| `ui()` / `ui(driverName)` | `UiWorkspace` for the driver (isolated context on a pooled shared browser) |
| `takeScreenshot()` / `(driverName)` | PNG `byte[]` of the active page |
| `captureHtmlSnapshot()` / `(driverName)` | MHTML `String` of the active page (CDP; best on Chromium) |
| `extractHtmlSkeleton()` / `(driverName)` | Compact HTML skeleton of the active page main frame (iframes + open shadow DOM) for LLM DOM / locator analysis |
| `getCurrentWindowHandle` / `getMainWindowHandle` | Window handles |
| `switchToWindow` / `closeWindow` | Multi-window control |
| `findVisibleElements(locator, parentElement, driverName)` | All matches for an AutoX locator; returns `ElementMatches` (total count, visible count, visible `UiElement` list). Optional parent is a prefix expression. `driverName` null uses the default driver |
| `startNetworkMonitor()` / `(driverName)` | `NetworkMonitor` — request/response / API calls; `close()` when done |
| `startNetworkCapture()` / `(driverName)` | `NetworkCapture` — xhr/fetch JSON + body files; `finish()` writes a temp `.zip` |
| `waitForSmartNetworkIdle(timeoutMillis, recordTimeoutMillis, ignoredPollingApiPatterns)` | Poll-based wait for non-polling `xhr`/`fetch` idle. Returns `Set<String>` of new poll URLs that **started after** `recordTimeoutMillis` |
| `startTracing()` / `(driverName)` | `TraceCapture` — `stop()` writes a temp trace `.zip` |
| `getDownloadFolder` / `cleanDownloadFolder` / `isDownloadsSupported` | Download directory helpers |
| `resetDriver` / `closeDriver` / `close` | Reset or tear down **workspace/context** (shared browsers stay warm) |
| `getResourceUrl(path)` | Resolve path against plugin `base-url` |
| Dialog helpers (`pollDialog`, `hasPendingDialog`, …) | Alert/confirm/prompt queue (`UiDialog`; same model as `ui-handle-*` steps) |

Browser pool: `-Dautox.playwright.browserPoolSize` (default `1`). Plugin config: `action-timeout-millis` (default `3000`).

Network / tracing examples (keep Playwright work inside `execute`):

```java
Set<String> newPolling = session.getPluginSession(PlaywrightPlugin.class)
		.execute(ui -> ui.waitForSmartNetworkIdle(
				15_000,
				3_000,
				Set.of("/heartbeat", "/api/users/[^/]+/poll")));

session.getPluginSession(PlaywrightPlugin.class).execute(ui ->
{
	try(NetworkMonitor monitor = ui.startNetworkMonitor())
	{
		// UI work on interactive worker...
		List<NetworkMonitor.NetworkCall> apis = monitor.getApiCalls();
	}
	return null;
});
```

Details: [08-ui-automation.md](08-ui-automation.md) (steps), [smart wait](08-ui-automation.md#smart-wait-for-network-idle-ignore-polling-apis), [network monitor](08-ui-automation.md#network-monitor-java-api), [trace capture](08-ui-automation.md#trace-capture-java-api).

## Context attribute dump

When execution pauses, `ServerMssgExecutionPaused` carries a serializable dump of context attributes and function params:

```java
if (event instanceof ServerMssgExecutionPaused)
{
    ServerMssgExecutionPaused paused = (ServerMssgExecutionPaused) event;

    Map<String, KeyValue> attrs = paused.getContextAttr();
    Map<String, KeyValue> params = paused.getParams();

    for (KeyValue kv : attrs.values())
    {
        String name = kv.getName();
        String type = kv.getType();
        Integer size = kv.getSize();          // for list/map
        Object value = SerializationUtils.deserialize(kv.getValue());
        // present dump to host UI / logs
    }
}
```

After **paused step execution**, `ServerMssgStepExecuted.getContextAttr()` provides an updated dump for that request.

You can also inspect live attributes from the host **after** a non-debug `runFunction` / `executeSteps` via `AutomationContext.getAttribute` / `getAttributeMap` (execution context for that call may be gone depending on cleanup — prefer globals or return values when the host needs results).

## Debug session (`AutoxDebugSession`)

Extends `AutoxSession` and enables in-process debug mode with an `IDebugEventSink` (default: `InProcessDebugEventSink`).

### Start with a sink listener

Pause events are delivered **asynchronously** on the sink dispatcher thread. Call resume / step / eval from that listener (or another host thread) — **never** from the paused execution thread (deadlock).

```java
InProcessDebugEventSink sink = new InProcessDebugEventSink();
AtomicReference<AutoxDebugSession> sessionRef = new AtomicReference<>();

sink.addListener(event ->
{
    if (event instanceof ServerMssgExecutionPaused)
    {
        ServerMssgExecutionPaused paused = (ServerMssgExecutionPaused) event;
        String executionId = paused.getExecutionId();

        // dump: paused.getContextAttr(), paused.getParams()
        // then continue:
        sessionRef.get().resume(executionId);
    }
    else if (event instanceof ServerMssgExecutionReleased)
    {
        // optional: notice release
    }
});

try (AutoxDebugSession session = AutoxDebugSession.start(
        ContentStream.fromFile(appConfig), args, sink))
{
    sessionRef.set(session);
    session.loadXml(ContentStream.fromString(xml, "host:flow.xml"));

    Function fn = session.getAutomationContext().getGlobalFunction("dbgPauseFn");
    IStep first = fn.getSteps().get(0);
    session.addDebugPoint(new DebugPoint(
            first.getLocation().getPath(), first.getLineNumber(), null));

    Object result = session.runFunction("dbgPauseFn");
}
```

### Breakpoints

```java
session.addDebugPoint(new DebugPoint(filePath, lineNumber, condition));
session.setDebugPoints(collection);
session.removeDebugPoint(filePath, lineNumber);
Collection<DebugPoint> points = session.getDebugPoints();
```

`DebugPoint` fields: `filePath`, `lineNumber`, optional FreeMarker/condition string, `singlePauseOnly`.

File path must match the location used when XML was loaded (e.g. path from `IStep.getLocation()` after `loadXml` with a given `sourceName`).

### Debug operations

All take the `executionId` from `ServerMssgExecutionPaused`. Optional `ignoreError` flag for error-points:

| Method | Effect |
|--------|--------|
| `resume(executionId)` | Continue to next breakpoint |
| `stepOver(executionId)` | Next step at same level |
| `stepInto(executionId)` | Step into nested callable |
| `stepReturn(executionId)` | Step out to caller |
| `dropToFrame(executionId, stackElementId)` | Drop to stack frame (`stackElementId` from pause stack) |

Underlying ops map to `DebugOp`: `RESUME`, `STEP_OVER`, `STEP_INTO`, `STEP_RETURN`.

### Eval while paused

```java
String requestId = session.evalWhilePaused(executionId, "int: 21");
// Result arrives as ServerMssgEvalExprResult on the sink
// Correlate with requestId; deserialize result bytes
```

```java
if (event instanceof ServerMssgEvalExprResult)
{
    ServerMssgEvalExprResult result = (ServerMssgEvalExprResult) event;
    if (requestId.equals(result.getRequestId()) && result.isSuccessful())
    {
        Object value = SerializationUtils.deserialize(result.getResult());
        session.resume(executionId);
    }
}
```

Expression syntax is the same prefix-expression language used in steps (see [06-expressions.md](06-expressions.md)).

### Execute steps while paused

Same interactive step path as Prism; **`sourceName` is required**:

```java
String requestId = session.executeStepsWhilePaused(
    executionId,
    "<s:ui-log-screen-shot name=\"paused.png\"/>"
  + "<s:set expression=\"debugNote\" value=\"string: from-host\"/>",
    "host:paused-steps.xml");

// Completion: ServerMssgStepExecuted on the sink (requestId + contextAttr dump)
```

Returns `null` when the snippet only reloaded definitions (no steps).

## Typical embed patterns

### Mode 1 — load once, run many functions

```java
try (AutoxSession session = AutoxSession.startInteractive(ContentStream.fromFile(appConfig), args))
{
    session.loadXml(ContentStream.fromString(suiteXml, "host:checkout-flow.xml"));
    session.runFunction("login");
    Object orderId = session.runFunction("checkout", checkoutParams);
}
```

### Mode 2 — ad-hoc steps from the host

```java
// Optional: validate first (no side effects / no reload registration)
session.compileSteps("<s:rest-invoke-get uri=\"/health\"/>");

session.executeSteps("<s:rest-invoke-get uri=\"/health\"/>");
session.executeSteps("<s:assert-equals actual=\"prop: attr.result.statusCode\" expected=\"int: 200\"/>");
```

### Mode 3 — interactive debug / agent host

Use `AutoxDebugSession` + sink: set breakpoints → `runFunction` → on pause dump attrs / screenshot / eval → `resume` / step ops.

## Error and lifecycle checklist

| Situation | Behavior |
|-----------|----------|
| Second session start on a thread that already has a bound context | `InvalidStateException` (context already active on that thread) |
| Same `-rf` folder already locked by another session | `InvalidStateException` (report folder lock) |
| Mock/debug port already in use | `InvalidStateException` on server start |
| Call after `close()` | `InvalidStateException` (session closed) |
| `runFunction` / `executeSteps` / `getPluginSession` on Default session | `InvalidStateException` (interactive only) |
| Function / steps errored | `InvalidStateException` with status message |
| Unknown function | `InvalidArgumentException` |
| Empty step XML (`compileSteps` / `executeSteps`) | `InvalidArgumentException` |

After close, `AutomationContext.getInstance()` is cleared on the bound thread so another session can start there. Concurrent sessions on other threads are unaffected.

## Packages cheat sheet

| Type | Package |
|------|---------|
| `AutoxSession`, `AutoxDebugSession`, `IPluginSessionHandle` | `com.yukthitech.autox.session` |
| `ContentStream` | `com.yukthitech.autox.common` |
| `InProcessDebugEventSink` | `com.yukthitech.autox.debug` |
| `DebugPoint`, `DebugOp`, pause/eval messages | `com.yukthitech.autox.debug.common` |
| `PlaywrightPlugin` / `PlaywrightPluginSession` | `com.yukthitech.autox.plugin.ui` |

## Tests as examples

In the AutoX repo:

- `TAutoxSession` — `startInteractive`, `session.execute` attribute fetch / worker rename, child-thread UI/snapshot/`runFunction`, Default rejects interactive APIs
- `TAutoxDebugSession` — in-process pause/resume and `evalWhilePaused`
- `TAutomation#testParallelExecution` — two concurrent `AutomationLauncher.main` runs against `ui-parallel-test-suites` / `app-configuration-ui-parallel.xml`
