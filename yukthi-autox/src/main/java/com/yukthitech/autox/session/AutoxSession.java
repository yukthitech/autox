/**
 * Copyright (c) 2022 "Yukthi Techsoft Pvt. Ltd." (http://yukthitech.com)
 * 
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * 
 *  http://www.apache.org/licenses/LICENSE-2.0
 * 
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.yukthitech.autox.session;

import java.io.File;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.yukthitech.autox.AutomationFileLoader;
import com.yukthitech.autox.AutomationLauncher;
import com.yukthitech.autox.common.ContentStream;
import com.yukthitech.autox.context.AutomationContext;
import com.yukthitech.autox.debug.server.DebugFlowManager;
import com.yukthitech.autox.event.AutomationEventManager;
import com.yukthitech.autox.exec.ExecutionPool;
import com.yukthitech.autox.exec.StepsExecutor;
import com.yukthitech.autox.exec.report.ReportDataManager;
import com.yukthitech.autox.interactive.InteractiveXmlSupport;
import com.yukthitech.autox.interactive.StepHolder;
import com.yukthitech.autox.plugin.IPlugin;
import com.yukthitech.autox.plugin.IPluginSession;
import com.yukthitech.autox.test.FunctionParam;
import com.yukthitech.autox.test.FunctionRef;
import com.yukthitech.utils.exceptions.InvalidArgumentException;
import com.yukthitech.utils.exceptions.InvalidStateException;

/**
 * Owns {@link AutomationContext} and plugin lifecycle for a single automation run.
 * <p>
 * <b>Normal / CLI</b> ({@link #start}): {@link DefaultContextWrapper} — suite executors use the
 * plugin session pool. {@link #executeSteps}, {@link #runFunction}, and {@link #getPluginSession}
 * are not available.
 * </p>
 * <p>
 * <b>Interactive embed</b> ({@link #startInteractive}): {@link InteractiveContextWrapper} keeps a
 * live executor on one worker thread so the same plugin/browser session stays checked out until
 * {@link #close()} (debug-style). Host threads may call interactive APIs; work is marshaled onto
 * that worker. Use {@link #execute} for execution-bound context work (attributes, thread name / MDC)
 * and {@link IPluginSessionHandle#execute} for Playwright capture/ops.
 * When {@code -rf} is set, {@link #close()} generates an HTML report for all
 * {@link #runFunction} / {@link #executeSteps} invocations; omit {@code -rf} for Log4j-only logging.
 * The report folder is exclusively locked for the session lifetime (concurrent sessions need
 * distinct {@code -rf} paths or the second start fails). Prefer a local filesystem for
 * {@code -rf}; Java {@code FileLock} is advisory and can be unreliable on NFS/SMB.
 * </p>
 * <p>
 * <b>Thread-bound context:</b> {@link AutomationContext} is published via {@link ThreadLocal}
 * ({@link AutomationContext#getInstance()}) on the execution / interactive-worker thread.
 * Concurrent sessions on different threads are allowed. Parallel pool workers inherit the parent
 * context via {@link AutomationContext#inheritContext}. Interactive hosts are not bound to the
 * context on the caller thread — use {@link #execute} for execution-scoped APIs (attributes,
 * plugin stack); {@link #getAutomationContext()} is fine for host-safe lookups such as
 * {@link AutomationContext#getGlobalFunction}. Each session uses a UUID subfolder under the
 * configured work-directory base (base contents are never cleared); that subfolder is deleted
 * when the session closes.
 * </p>
 * <p>
 * <b>Multi-session in one JVM:</b> callers must use distinct mock-server and debug-server ports
 * (occupied ports throw). Report folders are exclusively locked (local disk; see above).
 * Use distinct persistence backends or key namespaces when sessions share a DB.
 * Prefix expressions (annotated), FreeMarker methods, and {@code AutomationRegistry} are
 * app/classpath scoped — shared across sessions; avoid conflicting {@code init}/{@code reload}/
 * {@code reset} of those while sessions run. Prefer {@code -el}/{@code --event-listeners} for
 * per-session automation listeners ({@code -Dautox.eventListeners} remains process-wide; duplicate
 * listener types are ignored). JVM {@code System} properties (including Selenium driver props) are
 * process-wide — keep them identical across concurrent sessions or avoid conflict.
 * </p>
 * <pre>
 * try (AutoxSession session = AutoxSession.startInteractive(ContentStream.fromFile(appConfigFile), args))
 * {
 *     session.execute(ctx -&gt; {
 *         Thread.currentThread().setName("autox-checkout");
 *         return null;
 *     });
 *     session.loadXml(ContentStream.fromString(suiteXml, "host:checkout-flow.xml"));
 *     session.runFunction("login");
 *     Object flag = session.execute(ctx -&gt; ctx.getAttribute("ready"));
 *     String mhtml = session.getPluginSession(PlaywrightPlugin.class)
 *             .execute(ui -&gt; ui.captureHtmlSnapshot());
 * }
 * </pre>
 * For breakpoints / pause / step / paused {@code eval}, use {@link AutoxDebugSession}.
 *
 * @author akranthikiran
 */
public class AutoxSession implements AutoCloseable
{
	private static final Logger logger = LogManager.getLogger(AutoxSession.class);
	
	private static final String FUNCTION_RETURN_ATTR = "autoxSession.functionReturn";
	
	final IContextWrapper contextWrapper;
	
	private boolean closed;
	
	private boolean testSuiteFilesLoaded;
	
	protected AutoxSession(IContextWrapper contextWrapper)
	{
		this.contextWrapper = contextWrapper;
	}
	
	/**
	 * Starts an interactive session: dedicated worker, live executor, same browser across calls.
	 * Supports {@link #executeSteps}, {@link #runFunction}, and {@link #getPluginSession}.
	 */
	public static AutoxSession startInteractive(ContentStream appConfiguration, String[] extendedCommandLineArgs) throws Exception
	{
		return startInteractive(appConfiguration, extendedCommandLineArgs, new AutomationEventManager());
	}
	
	/**
	 * Starts an interactive session with a custom event manager.
	 */
	public static AutoxSession startInteractive(ContentStream appConfiguration, String[] extendedCommandLineArgs,
			AutomationEventManager automationEventManager) throws Exception
	{
		return new AutoxSession(InteractiveContextWrapper.create(appConfiguration, extendedCommandLineArgs, automationEventManager));
	}
	
	/**
	 * Starts a normal / CLI session (plugin pool; no interactive APIs).
	 */
	public static AutoxSession start(ContentStream appConfiguration, String[] extendedCommandLineArgs,
			AutomationEventManager automationEventManager) throws Exception
	{
		return new AutoxSession(new DefaultContextWrapper(
				createContext(appConfiguration, extendedCommandLineArgs, automationEventManager)));
	}
	
	/**
	 * Creates and wires a new {@link AutomationContext} for a session.
	 */
	protected static AutomationContext createContext(ContentStream appConfiguration, String[] extendedCommandLineArgs,
			AutomationEventManager automationEventManager) throws Exception
	{
		if(AutomationContext.getInstance() != null)
		{
			throw new InvalidStateException(
					"An AutomationContext is already active on this thread. Close the current AutoxSession before starting another.");
		}
		
		if(appConfiguration == null)
		{
			throw new InvalidArgumentException("Application configuration content cannot be null");
		}
		
		if(extendedCommandLineArgs == null)
		{
			extendedCommandLineArgs = new String[0];
		}
		
		if(automationEventManager == null)
		{
			automationEventManager = new AutomationEventManager();
		}
		
		AutomationContext context = AutomationLauncher.loadAutomationContext(appConfiguration, extendedCommandLineArgs, automationEventManager);
		context.setAutomationEventManager(automationEventManager);
		if(context.getBasicArguments() != null)
		{
			automationEventManager.addListenersFromCli(context.getBasicArguments().getEventListeners());
		}
		context.setStepsExecutor(new StepsExecutor());
		context.setDebugFlowManager(new DebugFlowManager());
		context.setReportDataManager(new ReportDataManager());
		context.setExecutionPool(new ExecutionPool());
		return context;
	}
	
	protected void ensureOpen()
	{
		if(closed)
		{
			throw new InvalidStateException("AutoxSession is already closed");
		}
	}
	
	void ensureInteractive()
	{
		if(!contextWrapper.isInteractive())
		{
			throw new InvalidStateException(
					"This operation is only available on an interactive AutoxSession (use startInteractive)");
		}
	}
	
	/**
	 * Returns the session {@link AutomationContext}. On interactive sessions the reference is
	 * obtained on the worker but returned to the caller thread — do <b>not</b> call
	 * execution-scoped APIs (e.g. {@link AutomationContext#getAttribute}) on the host thread;
	 * use {@link #execute} instead. Host-safe examples: {@link AutomationContext#getGlobalFunction},
	 * {@link AutomationContext#getReportFolder}.
	 */
	public AutomationContext getAutomationContext()
	{
		ensureOpen();
		return contextWrapper.execute(ctx -> ctx);
	}
	
	/**
	 * Runs {@code func} with this session's {@link AutomationContext}. On interactive sessions,
	 * work is marshaled onto the live worker thread (same as {@link IPluginSessionHandle#execute}).
	 * On normal / CLI sessions, {@code func} runs on the caller thread.
	 * <p>
	 * Use this to read/write execution-scoped state (attributes, etc.) from a host thread, and
	 * optionally to rename the interactive worker ({@link Thread#setName}) or set Log4j
	 * {@code ThreadContext} / MDC so multi-session Autox logs are distinguishable. Do not
	 * capture or return the {@link AutomationContext} for later use on another thread — return
	 * extracted values only.
	 * </p>
	 *
	 * @param func work that receives the session context
	 * @return result of {@code func}
	 */
	public <T> T execute(Function<AutomationContext, T> func)
	{
		ensureOpen();
		
		if(func == null)
		{
			throw new InvalidArgumentException("Execute function cannot be null");
		}
		
		return contextWrapper.execute(func);
	}
	
	/**
	 * Returns a handle that runs plugin-session work on the interactive live-executor thread.
	 * Interactive sessions only.
	 *
	 * @param pluginType plugin class (e.g. PlaywrightPlugin.class)
	 */
	public <S extends IPluginSession> IPluginSessionHandle<S> getPluginSession(Class<? extends IPlugin<?, S>> pluginType)
	{
		ensureOpen();
		ensureInteractive();
		
		if(pluginType == null)
		{
			throw new InvalidArgumentException("Plugin type cannot be null");
		}
		
		return new PluginSessionHandle<>(this, pluginType);
	}
	
	public boolean isClosed()
	{
		return closed;
	}
	
	public boolean isInteractive()
	{
		return contextWrapper.isInteractive();
	}
	
	/**
	 * Loads test suites (and global functions) from suite files under folders configured in the
	 * application configuration / CLI args. Idempotent for a given session.
	 */
	public void loadTestSuiteFiles()
	{
		ensureOpen();
		
		if(testSuiteFilesLoaded)
		{
			return;
		}
		
		contextWrapper.execute(ctx ->
		{
			AutomationFileLoader.loadTestSuites(ctx, true);
			return null;
		});
		testSuiteFilesLoaded = true;
	}
	
	/**
	 * Loads suite/function XML from a {@link ContentStream}. The stream's source name is used
	 * for location attribution (logs / debugging of loaded functions).
	 */
	public void loadXml(ContentStream content)
	{
		ensureOpen();
		
		if(content == null)
		{
			throw new InvalidArgumentException("Content stream cannot be null");
		}
		
		Set<String> errors = contextWrapper.execute(ctx -> AutomationFileLoader.loadTestXml(content, true));
		throwIfLoadErrors(content.getSourceName(), errors);
	}
	
	/**
	 * Parses and validates dynamic step XML without executing it.
	 *
	 * @param stepXml step XML snippet (same form as {@link #executeSteps})
	 */
	public void compileSteps(String stepXml)
	{
		ensureOpen();
		
		if(StringUtils.isBlank(stepXml))
		{
			throw new InvalidArgumentException("Steps XML cannot be empty");
		}
		
		contextWrapper.execute(ctx ->
		{
			InteractiveXmlSupport.parseSteps(ctx, stepXml);
			return null;
		});
	}
	
	/**
	 * Parses and executes dynamic step XML under the live interactive executor.
	 * Interactive sessions only.
	 */
	public void executeSteps(String stepXml)
	{
		ensureOpen();
		ensureInteractive();
		
		if(StringUtils.isBlank(stepXml))
		{
			throw new InvalidArgumentException("Steps XML cannot be empty");
		}
		
		contextWrapper.execute(ctx ->
		{
			File dynamicSource = InteractiveXmlSupport.nextDynamicSourceFile(ctx);
			StepHolder stepHolder = InteractiveXmlSupport.parseSteps(ctx, stepXml);
			stepHolder.updateLocations(dynamicSource, 1);
			boolean reloadingDone = InteractiveXmlSupport.applyReloads(ctx, stepHolder, null);
			
			if(CollectionUtils.isEmpty(stepHolder.getSteps()))
			{
				if(reloadingDone)
				{
					return null;
				}
				
				throw new InvalidArgumentException("No steps found to execute");
			}
			
			InteractiveSessionExecutor liveExecutor = liveExecutor();
			InteractiveReportEntry entry = liveExecutor.nextInvocationEntry("executeSteps", "Dynamic executeSteps");
			InteractiveInvocationExecutor reportChild = liveExecutor.beginInvocation(entry);
			
			try
			{
				ctx.getStepsExecutor().execute(stepHolder.getSteps(), null, null);
				liveExecutor.endInvocation(reportChild, true, null);
			}catch(RuntimeException ex)
			{
				liveExecutor.endInvocation(reportChild, false, ex.getMessage());
				throw ex;
			}catch(Exception ex)
			{
				liveExecutor.endInvocation(reportChild, false, ex.getMessage());
				throw new InvalidStateException("executeSteps failed: {}", ex.getMessage(), ex);
			}
			
			return null;
		});
	}
	
	/**
	 * Runs a loaded global function with no parameters. Interactive sessions only.
	 */
	public Object runFunction(String name)
	{
		return runFunction(name, null);
	}
	
	/**
	 * Runs a loaded global function under the live interactive executor (same browser across calls).
	 * Interactive sessions only.
	 */
	public Object runFunction(String name, Map<String, Object> params)
	{
		ensureOpen();
		ensureInteractive();
		
		return contextWrapper.execute(ctx ->
		{
			com.yukthitech.autox.test.Function function = ctx.getGlobalFunction(name);
			
			if(function == null)
			{
				throw new InvalidArgumentException("No function found with specified name: {}", name);
			}
			
			FunctionRef funcRef = new FunctionRef(function.getName(), FUNCTION_RETURN_ATTR);
			funcRef.setLocation(function.getLocation(), function.getLineNumber());
			
			if(params != null)
			{
				for(Map.Entry<String, Object> entry : params.entrySet())
				{
					funcRef.addParam(new FunctionParam(entry.getKey(), entry.getValue()));
				}
			}
			
			InteractiveSessionExecutor liveExecutor = liveExecutor();
			InteractiveReportEntry reportEntry = liveExecutor.nextInvocationEntry(function.getName(),
					function.getDescription() != null ? function.getDescription() : function.getName());
			InteractiveInvocationExecutor reportChild = liveExecutor.beginInvocation(reportEntry);
			
			try
			{
				ctx.getStepsExecutor().execute(Arrays.asList(funcRef), null, null);
				liveExecutor.endInvocation(reportChild, true, null);
			}catch(RuntimeException ex)
			{
				liveExecutor.endInvocation(reportChild, false, ex.getMessage());
				throw ex;
			}catch(Exception ex)
			{
				liveExecutor.endInvocation(reportChild, false, ex.getMessage());
				throw new InvalidStateException("Function '{}' failed: {}", name, ex.getMessage(), ex);
			}
			
			Object result = ctx.getAttribute(FUNCTION_RETURN_ATTR);
			ctx.removeAttribute(FUNCTION_RETURN_ATTR);
			return result;
		});
	}
	
	private InteractiveSessionExecutor liveExecutor()
	{
		return ((InteractiveContextWrapper) contextWrapper).getLiveExecutor();
	}
	
	/**
	 * Closes session-owned resources. Idempotent. Does not call {@code System.exit}.
	 */
	@Override
	public synchronized void close()
	{
		if(closed)
		{
			return;
		}
		
		try
		{
			AutomationContext ctx = getAutomationContext();
			
			if(!ctx.waitForChildContext(120_000L))
			{
				logger.warn(
						"Timed out waiting for child threads to release AutomationContext (childActiveCount still non-zero)");
			}
		}catch(InterruptedException ex)
		{
			Thread.currentThread().interrupt();
			logger.warn("Interrupted while waiting for child AutomationContext threads", ex);
		}catch(Exception ex)
		{
			logger.warn("Error while waiting for child AutomationContext threads before close", ex);
		}
		
		closed = true;
		
		try
		{
			contextWrapper.close();
		}catch(Exception ex)
		{
			logger.warn("Error while closing context wrapper", ex);
		}
	}
	
	private static void throwIfLoadErrors(String sourceName, Set<String> errors)
	{
		if(errors == null || errors.isEmpty())
		{
			return;
		}
		
		String errorStr = errors.stream().collect(Collectors.joining("\n"));
		throw new InvalidStateException("Failed to load XML from source '{}':\n{}", sourceName, errorStr);
	}
}
