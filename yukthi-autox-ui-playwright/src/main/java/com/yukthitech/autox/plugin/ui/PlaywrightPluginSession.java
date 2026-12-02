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
package com.yukthitech.autox.plugin.ui;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.microsoft.playwright.PlaywrightException;
import com.yukthitech.autox.config.ErrorDetails;
import com.yukthitech.autox.context.AutomationContext;
import com.yukthitech.autox.context.ReportLogFile;
import com.yukthitech.autox.exec.report.LogLevel;
import com.yukthitech.autox.plugin.AbstractPluginSession;
import com.yukthitech.autox.plugin.ui.common.Dimension;
import com.yukthitech.autox.plugin.ui.common.Point;
import com.yukthitech.autox.plugin.ui.common.UiAutomationUtils;
import com.yukthitech.autox.plugin.ui.common.UiElement;
import com.yukthitech.autox.prefix.PrefixExpressionFactory;
import com.yukthitech.utils.exceptions.InvalidArgumentException;
import com.yukthitech.utils.exceptions.InvalidStateException;

/**
 * Session of playwright plugin. For each driver name, this session maintains a {@link UiWorkspace} (an isolated
 * browser context with window handles, current frame and pending dialogs), which is opened on a shared, pooled browser
 * managed by {@link PlaywrightManager}. Closing the session closes only the workspaces (contexts); browsers stay warm.
 * <p>
 * Dialogs (alert/confirm/prompt): see {@link UiWorkspace}.
 * 
 * @author akiran
 */
public class PlaywrightPluginSession extends AbstractPluginSession<PlaywrightPluginSession, PlaywrightPlugin>
{
	private static Logger logger = LogManager.getLogger(PlaywrightPluginSession.class);
	
	/**
	 * Handle of the main window.
	 */
	public static final String MAIN_WINDOW_HANDLE = UiWorkspace.MAIN_WINDOW_HANDLE;

	private final Map<String, UiWorkspace> workspaces = new HashMap<>();
	
	private final String defaultDriverName;
	
	private final String sessionId = UUID.randomUUID().toString();
	
	public PlaywrightPluginSession(PlaywrightPlugin parentPlugin, String defaultDriverName)
	{
		super(parentPlugin);
		this.defaultDriverName = defaultDriverName;
		
		AutomationContext.getInstance().getEventManager().invokePluginEventHandler(this, IUiEvent.EVENT_INIT, null);
	}
	
	/**
	 * Gets the resource url.
	 *
	 * @param resource the resource
	 * @return the resource url
	 */
	public String getResourceUrl(String resource)
	{
		if(!resource.startsWith("/"))
		{
			resource = "/" + resource;
		}
		
		return parentPlugin.getBaseUrl() + resource;
	}
	
	private String resolveName(String name)
	{
		if(StringUtils.isBlank(name))
		{
			if(StringUtils.isBlank(defaultDriverName))
			{
				throw new InvalidStateException("No default driver specified");
			}
			
			return defaultDriverName;
		}
		
		return name;
	}
	
	private UiWorkspace createWorkspace(String name)
	{
		PlaywrightDriverConfig driverConfig = parentPlugin.getDriverConfig(name);
		
		if(driverConfig == null)
		{
			throw new InvalidArgumentException("No driver found with specified name: {}", name);
		}
		
		//close old workspace, if any
		UiWorkspace oldWorkspace = workspaces.remove(name);
		
		if(oldWorkspace != null)
		{
			oldWorkspace.close();
		}
		
		try
		{
			if(driverConfig.getDownloadFolder() != null)
			{
				FileUtils.forceMkdir(new File(driverConfig.getDownloadFolder(), sessionId));
			}
		}catch(Exception ex)
		{
			throw new InvalidStateException("Failed to initialize driver with name: " + name, ex);
		}
		
		UiWorkspace workspace = PlaywrightManager.getInstance().openWorkspace(
				driverConfig, parentPlugin.getActionTimeoutMillis(), driverConfig.getDefaultPage());
		
		workspaces.put(name, workspace);
		return workspace;
	}
	
	/**
	 * Fetches the workspace for specified driver name. If not available, creates new one.
	 * 
	 * @param name name of the driver. If null, default driver will be used.
	 * @return workspace of the driver
	 */
	public UiWorkspace ui(String name)
	{
		name = resolveName(name);
		
		UiWorkspace workspace = this.workspaces.get(name);
		
		if(workspace != null && !workspace.isClosed())
		{
			return workspace;
		}
		
		return createWorkspace(name);
	}
	
	/**
	 * Fetches the workspace of the default driver.
	 */
	public UiWorkspace ui()
	{
		return ui(null);
	}

	/**
	 * Starts network monitoring on the default driver's browser context.
	 * Caller must {@link NetworkMonitor#close()} when finished.
	 */
	public NetworkMonitor startNetworkMonitor()
	{
		return startNetworkMonitor(null);
	}

	/**
	 * Starts network monitoring on the specified driver's browser context.
	 * Captures request/response traffic across all pages of that context until {@link NetworkMonitor#close()}.
	 *
	 * @param driverName driver name; null uses the default driver
	 * @return active monitor (AutoCloseable)
	 */
	public NetworkMonitor startNetworkMonitor(String driverName)
	{
		return ui(driverName).startNetworkMonitor();
	}

	/**
	 * Starts xhr/fetch network capture on the default driver's browser context.
	 * Call {@link NetworkCapture#finish()} when finished to write the zip.
	 */
	public NetworkCapture startNetworkCapture()
	{
		return startNetworkCapture(null);
	}

	/**
	 * Starts xhr/fetch network capture on the specified driver's browser context.
	 * Each call is written as JSON metadata plus external body files; {@link NetworkCapture#finish()}
	 * zips the capture directory.
	 *
	 * @param driverName driver name; null uses the default driver
	 * @return capture handle; call {@link NetworkCapture#finish()} to finalize the temp zip
	 */
	public NetworkCapture startNetworkCapture(String driverName)
	{
		return ui(driverName).startNetworkCapture();
	}

	/**
	 * Waits for meaningful (non-polling) API network activity on the default driver's browser context
	 * to become idle. See {@link UiWorkspace#waitForSmartNetworkIdle(long, long, Set)}.
	 *
	 * @param timeoutMillis max time to wait for smart network idle
	 * @param recordTimeoutMillis time after which newly started API traffic is collected as new polling APIs
	 * @param ignoredPollingApiPatterns immutable set of polling API URL regex patterns to ignore; may be {@code null} or empty
	 * @return newly identified polling API URLs that started after {@code recordTimeoutMillis}
	 */
	public Set<String> waitForSmartNetworkIdle(long timeoutMillis, long recordTimeoutMillis,
			Set<String> ignoredPollingApiPatterns)
	{
		return waitForSmartNetworkIdle(null, timeoutMillis, recordTimeoutMillis, ignoredPollingApiPatterns);
	}

	/**
	 * Waits for smart network idle on the specified driver. See {@link UiWorkspace#waitForSmartNetworkIdle(long, long, Set)}.
	 */
	public Set<String> waitForSmartNetworkIdle(String driverName, long timeoutMillis, long recordTimeoutMillis,
			Set<String> ignoredPollingApiPatterns)
	{
		return ui(driverName).waitForSmartNetworkIdle(timeoutMillis, recordTimeoutMillis, ignoredPollingApiPatterns);
	}

	/**
	 * Starts Playwright tracing on the default driver's browser context.
	 * Call {@link TraceCapture#stop()} when finished to write the trace zip.
	 */
	public TraceCapture startTracing()
	{
		return startTracing(null);
	}

	/**
	 * Starts Playwright tracing on the specified driver's browser context
	 * (screenshots, DOM snapshots, sources). Only one active trace per context.
	 *
	 * @param driverName driver name; null uses the default driver
	 * @return capture handle; call {@link TraceCapture#stop()} to finalize the temp zip
	 */
	public TraceCapture startTracing(String driverName)
	{
		return ui(driverName).startTracing();
	}

	/**
	 * Fetches the handle of the main window.
	 *
	 * @return the main window handle
	 */
	public String getMainWindowHandle(String name)
	{
		UiWorkspace workspace = this.workspaces.get(resolveName(name));
		return (workspace != null) ? MAIN_WINDOW_HANDLE : null;
	}
	
	/**
	 * Fetches the handle of the active window.
	 */
	public String getCurrentWindowHandle(String name)
	{
		return ui(name).getCurrentWindowHandle();
	}
	
	/**
	 * Fetches the handles of the currently open windows of the driver.
	 */
	public List<String> getWindowHandles(String name)
	{
		return ui(name).getWindowHandles();
	}
	
	/**
	 * Makes the window with specified handle/name as the active window.
	 * @param name driver name
	 * @param handleOrName handle or name of the window to switch to
	 */
	public void switchToWindow(String name, String handleOrName)
	{
		ui(name).switchWindow(handleOrName);
	}
	
	/**
	 * Closes the specified window. If handle/name is not specified, current window will be closed.
	 * @param name driver name
	 * @param handleOrName handle/name of the window to be closed. 
	 */
	public void closeWindow(String name, String handleOrName)
	{
		ui(name).closeWindow(handleOrName);
	}
	
	/**
	 * Finds elements for an AutoX locator on the current page or frame. Does not click or wait.
	 * An optional parent is evaluated as a prefix expression, the same way
	 * {@code AbstractParentUiStep.parentElement} is resolved, then used to scope the search.
	 *
	 * @param locator AutoX locator ({@code xpath: //button}, {@code id: ok}, or a bare name)
	 * @param parentElement optional parent. {@code null} or blank searches from the page or frame root.
	 *        A string is evaluated as a prefix expression. The result may be a {@link UiElement},
	 *        a ui-locator string, or a context attribute name holding a {@link UiElement}.
	 * @param driverName driver name; {@code null} or blank uses the default driver
	 * @return total match count and the visible matches
	 */
	public ElementMatches findVisibleElements(String locator, Object parentElement, String driverName)
	{
		if(StringUtils.isBlank(locator))
		{
			throw new InvalidArgumentException("Locator cannot be empty");
		}
		
		String resolvedDriver = resolveName(driverName);
		Object resolvedParent = resolveParentElement(parentElement);
		List<UiElement> matches = UiAutomationUtils.findElements(resolvedDriver, resolvedParent, locator);
		List<UiElement> visibleElements = new ArrayList<>();
		
		for(UiElement element : matches)
		{
			if(isReportedVisible(element))
			{
				visibleElements.add(element);
			}
		}
		
		return new ElementMatches(matches.size(), visibleElements);
	}
	
	/**
	 * Evaluates an optional parent the same way a step with {@code SourceType.EXPRESSION} does.
	 * A blank string is treated as no parent.
	 */
	private Object resolveParentElement(Object parentElement)
	{
		if(parentElement == null)
		{
			return null;
		}
		
		if((parentElement instanceof String) && StringUtils.isBlank((String) parentElement))
		{
			return null;
		}
		
		return PrefixExpressionFactory.getExpressionFactory().getValueByExpression(
				AutomationContext.getInstance(), parentElement);
	}
	
	/**
	 * Visible elements are kept. A Playwright failure (detached or not available) is treated as not visible.
	 */
	private static boolean isReportedVisible(UiElement element)
	{
		try
		{
			return element.isVisible();
		}catch(PlaywrightException ex)
		{
			logger.debug("Discarding matched element that is not available. Error: {}", String.valueOf(ex));
			return false;
		}
	}
	
	/**
	 * Polls the dialog queue for specified time and fetches the first dialog from it.
	 * @param name driver name
	 * @param timeoutMillis max time to wait for the dialog
	 * @return next dialog in the queue. Null if no dialog appeared within specified time.
	 */
	public UiDialog pollDialog(String name, long timeoutMillis)
	{
		return ui(name).pollDialog(timeoutMillis);
	}
	
	/**
	 * Checks if there is any dialog in the queue (handled by listener or not), which is yet to be fetched by dialog handling steps.
	 */
	public boolean hasQueuedDialog(String name)
	{
		return ui(name).hasQueuedDialog();
	}
	
	/**
	 * Checks if there is any dialog which is waiting to be handled.
	 */
	public boolean hasPendingDialog(String name)
	{
		UiWorkspace workspace = this.workspaces.get(resolveName(name));
		
		if(workspace == null)
		{
			return false;
		}
		
		return workspace.hasPendingDialog();
	}
	
	/**
	 * Fetches the browser (outer window) size.
	 */
	public Dimension getBrowserSize(String name)
	{
		return ui(name).getBrowserSize();
	}
	
	/**
	 * Fetches the browser (outer window) position.
	 */
	public Point getBrowserPosition(String name)
	{
		return ui(name).getBrowserPosition();
	}
	
	/**
	 * Moves the mouse to specified absolute position (relative to view port) and tracks the position.
	 */
	public void moveMouseTo(String name, double x, double y)
	{
		ui(name).moveMouseTo(x, y);
	}
	
	/**
	 * Moves the mouse by specified offset from the last known mouse position.
	 */
	public void moveMouseBy(String name, double xOffset, double yOffset)
	{
		ui(name).moveMouseBy(xOffset, yOffset);
	}
	
	/**
	 * Takes screen shot of the active page of the default driver.
	 * @return png image content
	 */
	public byte[] takeScreenshot()
	{
		return takeScreenshot(null);
	}
	
	/**
	 * Takes screen shot of the active page of the driver.
	 * @param name driver name; if null, default driver is used
	 * @return png image content
	 */
	public byte[] takeScreenshot(String name)
	{
		return ui(name).screenshot();
	}
	
	/**
	 * Captures an MHTML snapshot of the active page of the default driver.
	 * @return MHTML content
	 */
	public String captureHtmlSnapshot()
	{
		return captureHtmlSnapshot(null);
	}
	
	/**
	 * Captures an MHTML snapshot of the active page of the driver.
	 * @param name driver name; if null, default driver is used
	 * @return MHTML content
	 */
	public String captureHtmlSnapshot(String name)
	{
		return ui(name).captureHtmlSnapshot();
	}
	
	/**
	 * Extracts a compact HTML skeleton of the active page of the default driver
	 * (main frame, including nested iframes and shadow DOM) for LLM DOM analysis.
	 * @return unified HTML skeleton
	 */
	public String extractHtmlSkeleton()
	{
		return extractHtmlSkeleton(null);
	}
	
	/**
	 * Extracts a compact HTML skeleton of the active page of the driver
	 * (main frame, including nested iframes and shadow DOM) for LLM DOM analysis.
	 * @param name driver name; if null, default driver is used
	 * @return unified HTML skeleton
	 */
	public String extractHtmlSkeleton(String name)
	{
		return ui(name).extractHtmlSkeleton();
	}
	
	/**
	 * Recreates the driver workspace. Existing workspace (if any) will be closed.
	 */
	public void resetDriver(String name)
	{
		createWorkspace(resolveName(name));
	}
	
	/**
	 * Returns true if downloads are supported by current driver.
	 * @return true if download automation is supported.
	 */
	public boolean isDownloadsSupported(String name)
	{
		name = resolveName(name);
		
		PlaywrightDriverConfig driverConfig = parentPlugin.getDriverConfig(name);
		return (driverConfig.getDownloadFolder() != null);
	}
	
	/**
	 * Fetches folder path when downloaded files can be expected.
	 * @return
	 */
	public String getDownloadFolder(String name)
	{
		name = resolveName(name);
		PlaywrightDriverConfig driverConfig = parentPlugin.getDriverConfig(name);

		String folder = driverConfig.getDownloadFolder();
		
		if(folder == null)
		{
			return null;
		}
		
		return new File(folder, sessionId).getPath();
	}
	
	/**
	 * Cleans the download folder.
	 */
	public void cleanDownloadFolder(String name)
	{
		String downloadFolder = getDownloadFolder(name); 
				
		if(downloadFolder == null)
		{
			return;
		}
		
		try
		{
			File folder = new File(downloadFolder);
			
			if(folder.exists())
			{
				FileUtils.forceDelete(folder);
			}
			
			FileUtils.forceMkdir(folder);
		}catch(Exception ex)
		{
			throw new InvalidStateException("Failed to clean download folder: {}", downloadFolder, ex);
		}
	}

	/* (non-Javadoc)
	 * @see com.yukthitech.autox.config.IPlugin#handleError(com.yukthitech.autox.AutomationContext, com.yukthitech.autox.config.ErrorDetails)
	 */
	@Override
	public void handleError(AutomationContext context, ErrorDetails errorDetails)
	{
		if(workspaces.isEmpty())
		{
			return;
		}

		for(Map.Entry<String, UiWorkspace> entry : new ArrayList<>(workspaces.entrySet()))
		{
			try
			{
				UiWorkspace workspace = entry.getValue();
				
				byte[] screenshot = workspace.screenshot();
				ReportLogFile reportLogFile = context.newLogFile("error-screenshot", "png");
				FileUtils.writeByteArrayToFile(reportLogFile.getFile(), screenshot);
				
				errorDetails.getExecutionLogger().logImage(
						String.format("Screen shot during error. [Driver name: %s]", entry.getKey()), 
						reportLogFile, LogLevel.ERROR);
				
				errorDetails.getExecutionLogger().error("During error browser details are: [Postition: {}, Size: {}]",
						workspace.getBrowserPosition(),
						workspace.getBrowserSize());
			}catch(PlaywrightException | InvalidStateException ex)
			{
				logger.warn("Found the session/page to be closed, so skipping taking screen shot. Error: {}", "" + ex);
			}catch(Exception ex)
			{
				logger.warn("An error occurred while taking error screen shot. Error: {}", "" + ex);
			}
		}
	}
	
	public void closeDriver(String driverName)
	{
		UiWorkspace workspace = this.workspaces.remove(resolveName(driverName));
		
		if(workspace == null)
		{
			return;
		}
		
		workspace.close();
	}
	
	@Override
	public void close()
	{
		for(UiWorkspace workspace : new ArrayList<>(this.workspaces.values()))
		{
			workspace.close();
		}
		
		workspaces.clear();
	}
}
