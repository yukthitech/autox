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
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.google.gson.JsonObject;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.CDPSession;
import com.microsoft.playwright.ConsoleMessage;
import com.microsoft.playwright.Dialog;
import com.microsoft.playwright.Download;
import com.microsoft.playwright.ElementHandle;
import com.microsoft.playwright.Frame;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.Request;
import com.microsoft.playwright.WebError;
import com.microsoft.playwright.options.Cookie;
import com.yukthitech.autox.plugin.ui.common.CookieData;
import com.yukthitech.autox.plugin.ui.common.Dimension;
import com.yukthitech.autox.plugin.ui.common.Point;
import com.yukthitech.autox.plugin.ui.common.UiCaptureUtils;
import com.yukthitech.autox.plugin.ui.common.UiElement;
import com.yukthitech.utils.exceptions.InvalidArgumentException;
import com.yukthitech.utils.exceptions.InvalidStateException;

/**
 * An isolated browser workspace: one {@link BrowserContext} (with its pages, current frame, pending dialogs
 * and mouse state) created on a pooled, shared {@link PlaywrightBrowser}.
 * <p>
 * All the playwright calls are executed on the browser thread through {@link PlaywrightBrowser#execute(Supplier)}.
 * Long waits are performed on the caller thread (sleep + brief event pump), so that browser thread is not held
 * for long durations. Closing the workspace closes only the context; the shared browser stays warm.
 * <p>
 * Dialogs (alert/confirm/prompt): A dialog listener is registered on every page. Dialogs are queued and can be
 * handled later using {@link #pollDialog(long)}. As modal dialogs block the action which triggered them,
 * alert (and beforeunload) dialogs are accepted immediately (after being queued, so that the message can
 * still be validated). Confirm and prompt dialogs are kept pending till they are handled.
 *
 * @author akiran
 */
public class UiWorkspace
{
	private static Logger logger = LogManager.getLogger(UiWorkspace.class);

	/**
	 * Handle of the main window.
	 */
	public static final String MAIN_WINDOW_HANDLE = "main";

	/**
	 * Resource types treated as API traffic when waiting for smart network idle.
	 */
	private static final Set<String> API_RESOURCE_TYPES = Set.of("xhr", "fetch");

	/**
	 * Quiet period with no tracked API traffic before considering the network idle.
	 */
	private static final long NETWORK_IDLE_QUIET_MILLIS = 500;

	/**
	 * Gap between polls done on caller thread.
	 */
	private static final long POLL_GAP_MILLIS = 100;

	/**
	 * Navigation timeout, which is larger than the action timeout.
	 */
	private static final double NAVIGATION_TIMEOUT_MILLIS = 30000;

	private final PlaywrightBrowser browser;

	private final boolean headless;

	private final double actionTimeoutMillis;

	private final BrowserContext context;

	/**
	 * Handle to page mapping, includes main page. Accessed only on browser thread.
	 */
	private final Map<String, Page> windows = new LinkedHashMap<>();

	private final Queue<UiDialog> dialogs = new ConcurrentLinkedQueue<>();

	private final Queue<Download> downloads = new ConcurrentLinkedQueue<>();

	private final AtomicBoolean downloadCapture = new AtomicBoolean(false);

	private Page mainPage;

	private Page activePage;

	/**
	 * Frame (under active page) in which operations should be performed. When null, main frame is used.
	 */
	private Frame currentFrame;

	private volatile double mouseX;

	private volatile double mouseY;

	private volatile boolean closed;

	/**
	 * Creates a workspace (new browser context with the main page) on the specified browser.
	 *
	 * @param browser pooled browser on which context is created
	 * @param headless whether the browser is headless
	 * @param actionTimeoutMillis default timeout for playwright actions
	 * @param defaultPage optional page to be opened in the main page
	 */
	UiWorkspace(PlaywrightBrowser browser, boolean headless, double actionTimeoutMillis, String defaultPage)
	{
		this.browser = browser;
		this.headless = headless;
		this.actionTimeoutMillis = actionTimeoutMillis;
		this.context = browser.newContext(headless, actionTimeoutMillis);

		try
		{
			browser.execute(() ->
			{
				context.setDefaultTimeout(actionTimeoutMillis);
				context.setDefaultNavigationTimeout(NAVIGATION_TIMEOUT_MILLIS);

				Page page = context.newPage();
				mainPage = page;
				activePage = page;
				registerPage(page, MAIN_WINDOW_HANDLE);

				//register for new pages (popups, new tabs)
				context.onPage(newPage -> registerPage(newPage, null));

				if(StringUtils.isNotBlank(defaultPage))
				{
					logger.debug("Taking workspace to default page: {}", defaultPage);
					page.navigate(defaultPage);
				}
			});
		}catch(RuntimeException ex)
		{
			closeQuietly();
			throw ex;
		}
	}

	// ---------------- Basic / internal helpers ----------------

	public boolean isHeadless()
	{
		return headless;
	}

	public double getActionTimeoutMillis()
	{
		return actionTimeoutMillis;
	}

	public boolean isClosed()
	{
		return closed;
	}

	/**
	 * Executes specified action on the browser thread. Intended to be used by ui element wrappers and other
	 * playwright aware classes of this plugin.
	 */
	public <T> T execute(Supplier<T> action)
	{
		return browser.execute(action);
	}

	/**
	 * Executes specified action on the browser thread.
	 */
	public void execute(Runnable action)
	{
		browser.execute(action);
	}

	/**
	 * Executes the specified function on the active page (on browser thread).
	 */
	<T> T withActivePage(Function<Page, T> function)
	{
		return browser.execute(() -> function.apply(getActivePage()));
	}

	/**
	 * Executes the specified function on the current frame (on browser thread).
	 */
	<T> T withCurrentFrame(Function<Frame, T> function)
	{
		return browser.execute(() -> function.apply(getCurrentFrame()));
	}

	/**
	 * Evaluates the specified script (function or expression) on the current frame.
	 */
	public Object evaluate(String script)
	{
		return withCurrentFrame(frame -> frame.evaluate(script));
	}

	/**
	 * Creates a locator for specified playwright selector, under current frame. Used to create ui elements.
	 */
	public Locator newLocator(String selector)
	{
		return withCurrentFrame(frame -> frame.locator(selector));
	}

	/**
	 * Processes the pending playwright events (dialogs, new pages, listeners). Safe to be invoked on any thread.
	 * Does not touch the page content, so it does not block when a modal dialog is open.
	 */
	public void pumpEvents()
	{
		try
		{
			browser.execute(() ->
			{
				Page page = findLivePage();

				if(page != null)
				{
					page.waitForTimeout(0);
				}
			});
		}catch(PlaywrightException | InvalidStateException ex)
		{
			logger.trace("Ignoring error while pumping events. Error: {}", String.valueOf(ex));
		}
	}

	/**
	 * Sleeps on caller thread and then pumps the pending events.
	 */
	void sleepAndPump(long millis)
	{
		sleep(millis);
		pumpEvents();
	}

	private static void sleep(long millis)
	{
		try
		{
			Thread.sleep(millis);
		}catch(InterruptedException ex)
		{
			Thread.currentThread().interrupt();
		}
	}

	// ---------------- Pages / windows ----------------

	private String handleOf(Page page)
	{
		for(Map.Entry<String, Page> entry : windows.entrySet())
		{
			if(entry.getValue() == page)
			{
				return entry.getKey();
			}
		}

		return null;
	}

	/**
	 * Registers specified page and adds required listeners. Invoked on browser thread.
	 */
	private void registerPage(Page page, String handle)
	{
		if(handleOf(page) != null)
		{
			return;
		}

		String finalHandle = handle;

		if(finalHandle == null)
		{
			finalHandle = "page-" + Integer.toHexString(System.identityHashCode(page));

			while(windows.containsKey(finalHandle))
			{
				finalHandle = finalHandle + "_";
			}
		}

		windows.put(finalHandle, page);

		page.onDialog(dialog -> onDialog(dialog));
		page.onDownload(download -> onDownload(download));

		page.onClose(closedPage ->
		{
			String closedHandle = handleOf(closedPage);

			if(closedHandle != null)
			{
				windows.remove(closedHandle);
			}

			if(activePage == closedPage)
			{
				activePage = null;
				currentFrame = null;
			}
		});
	}

	private void onDialog(Dialog dialog)
	{
		UiDialog uiDialog = new UiDialog(dialog, action -> browser.execute(action));
		dialogs.add(uiDialog);

		logger.debug("Encountered browser dialog: {}", uiDialog);

		//as alert and before-unload dialogs have only one possible action, accept them immediately, so that
		// the action which triggered them does not get blocked
		if("alert".equals(uiDialog.getType()) || "beforeunload".equals(uiDialog.getType()))
		{
			uiDialog.accept();
		}
	}

	private void onDownload(Download download)
	{
		if(downloadCapture.get())
		{
			downloads.add(download);
		}
	}

	private Page findLivePage()
	{
		if(activePage != null && !activePage.isClosed())
		{
			return activePage;
		}

		if(mainPage != null && !mainPage.isClosed())
		{
			return mainPage;
		}

		for(Page candidate : new ArrayList<>(windows.values()))
		{
			if(!candidate.isClosed())
			{
				return candidate;
			}
		}

		return null;
	}

	/**
	 * Fetches the active page. Invoked on browser thread.
	 */
	private Page getActivePage()
	{
		Page page = activePage;

		if(page != null && !page.isClosed())
		{
			return page;
		}

		//if active page is closed, fall back to main page or first available page
		currentFrame = null;

		if(mainPage != null && !mainPage.isClosed())
		{
			activePage = mainPage;
			return activePage;
		}

		for(Page candidate : new ArrayList<>(windows.values()))
		{
			if(!candidate.isClosed())
			{
				activePage = candidate;
				return candidate;
			}
		}

		throw new InvalidStateException("All the windows of the driver are closed. Reset the session to open new window.");
	}

	/**
	 * Fetches the frame in which current operations should be performed. Invoked on browser thread.
	 */
	private Frame getCurrentFrame()
	{
		Page page = getActivePage();
		Frame frame = currentFrame;

		if(frame != null && !frame.isDetached() && frame.page() == page)
		{
			return frame;
		}

		currentFrame = null;
		return page.mainFrame();
	}

	/**
	 * Finds the window with specified handle or window name (name specified during window.open()). Invoked on browser thread.
	 */
	private Page findWindow(String handleOrName)
	{
		Page page = windows.get(handleOrName);

		if(page != null && !page.isClosed())
		{
			return page;
		}

		for(Page candidate : new ArrayList<>(windows.values()))
		{
			if(candidate.isClosed())
			{
				continue;
			}

			try
			{
				Object windowName = candidate.evaluate("window.name");

				if(handleOrName.equals(windowName))
				{
					return candidate;
				}
			}catch(PlaywrightException ex)
			{
				logger.debug("Ignoring error while fetching window name. Error: {}", "" + ex);
			}
		}

		return null;
	}

	public String getMainWindowHandle()
	{
		return MAIN_WINDOW_HANDLE;
	}

	public String getCurrentWindowHandle()
	{
		return browser.execute(() -> handleOf(getActivePage()));
	}

	/**
	 * Fetches handles of currently open windows.
	 */
	public List<String> getWindowHandles()
	{
		return browser.execute(() -> new ArrayList<>(windows.keySet()));
	}

	/**
	 * Makes the window with specified handle/name as the active window.
	 *
	 * @param handleOrName handle or name of the window to switch to
	 */
	public void switchWindow(String handleOrName)
	{
		browser.execute(() ->
		{
			Page page = findWindow(handleOrName);

			if(page == null)
			{
				throw new InvalidArgumentException("No window found with handle/name: {}", handleOrName);
			}

			if(activePage != page)
			{
				activePage = page;
				currentFrame = null;
			}

			page.bringToFront();
		});
	}

	/**
	 * Closes the specified window. If handle/name is not specified, current window will be closed.
	 *
	 * @param handleOrName handle/name of the window to be closed.
	 */
	public void closeWindow(String handleOrName)
	{
		browser.execute(() ->
		{
			Page page = null;

			if(StringUtils.isBlank(handleOrName))
			{
				page = getActivePage();
			}
			else
			{
				page = findWindow(handleOrName);

				if(page == null)
				{
					throw new InvalidArgumentException("No window found with handle/name: {}", handleOrName);
				}
			}

			page.close();
		});
	}

	/**
	 * Opens a new window with specified name and url (using window.open of the current page).
	 * Caller is expected to poll and switch to the window.
	 */
	public void openWindow(String url, String name)
	{
		withActivePage(page ->
		{
			//script is wrapped in block, so that window object is not returned
			return page.evaluate("([url, winName]) => { window.open(url, winName); }", Arrays.asList(url, name));
		});
	}

	// ---------------- Navigation ----------------

	public void navigate(String url)
	{
		browser.execute(() ->
		{
			getActivePage().navigate(url);

			//navigation on page resets the frame context to main frame
			currentFrame = null;
		});
	}

	public void refresh()
	{
		browser.execute(() ->
		{
			getActivePage().reload();
			currentFrame = null;
		});
	}

	public String url()
	{
		return withActivePage(page -> page.url());
	}

	public String title()
	{
		return withActivePage(page -> page.title());
	}

	// ---------------- Frames ----------------

	/**
	 * Goes back to the main frame of the active page.
	 */
	public void switchToMainFrame()
	{
		browser.execute(() -> currentFrame = null);
	}

	/**
	 * Switches to the child frame (of current frame) with specified index.
	 *
	 * @throws InvalidStateException if no frame is found with index.
	 */
	public void switchToFrame(int index)
	{
		browser.execute(() ->
		{
			List<Frame> childFrames = getCurrentFrame().childFrames();

			if(index < 0 || index >= childFrames.size())
			{
				throw new InvalidStateException("No frame found with index {} (available child frames: {})", index, childFrames.size());
			}

			currentFrame = childFrames.get(index);
		});
	}

	/**
	 * Switches to the child frame (of current frame) with specified name or id.
	 *
	 * @return true if frame was found and switched to.
	 */
	public boolean switchToFrame(String nameOrId)
	{
		return browser.execute(() ->
		{
			Frame parent = getCurrentFrame();

			//check by name
			for(Frame child : parent.childFrames())
			{
				if(nameOrId.equals(child.name()))
				{
					currentFrame = child;
					return true;
				}
			}

			//check by id
			for(Frame child : parent.childFrames())
			{
				try
				{
					ElementHandle frameElement = child.frameElement();

					if(nameOrId.equals(frameElement.getAttribute("id")))
					{
						currentFrame = child;
						return true;
					}
				}catch(PlaywrightException ex)
				{
					logger.debug("Failed to fetch frame element. Error: {}", "" + ex);
				}
			}

			return false;
		});
	}

	/**
	 * Switches to the content frame of the specified frame element (iframe/frame tag).
	 *
	 * @return true if the element was a frame and switched to its content.
	 */
	public boolean switchToFrame(UiElement frameElement)
	{
		return frameElement.switchToContentFrame();
	}

	/**
	 * Switches to the content frame of the element pointed by the specified locator. Used by {@link UiElement}.
	 */
	public boolean switchToFrameOf(Locator frameLocator)
	{
		return browser.execute(() ->
		{
			ElementHandle handle = frameLocator.elementHandle();
			Frame frame = handle.contentFrame();

			if(frame == null)
			{
				return false;
			}

			currentFrame = frame;
			return true;
		});
	}

	// ---------------- Mouse ----------------

	/**
	 * Moves the mouse to specified absolute position (relative to view port) and tracks the position.
	 */
	public void moveMouseTo(double x, double y)
	{
		withActivePage(page ->
		{
			page.mouse().move(x, y);
			return null;
		});

		mouseX = x;
		mouseY = y;
	}

	/**
	 * Moves the mouse by specified offset from the last known mouse position.
	 */
	public void moveMouseBy(double xOffset, double yOffset)
	{
		moveMouseTo(mouseX + xOffset, mouseY + yOffset);
	}

	public void mouseDown()
	{
		withActivePage(page ->
		{
			page.mouse().down();
			return null;
		});
	}

	public void mouseUp()
	{
		withActivePage(page ->
		{
			page.mouse().up();
			return null;
		});
	}

	// ---------------- Browser window ----------------

	/**
	 * Fetches the browser (outer window) size.
	 */
	public Dimension getBrowserSize()
	{
		return withActivePage(page ->
		{
			Map<?, ?> res = (Map<?, ?>) page.evaluate("() => ({ width: window.outerWidth, height: window.outerHeight })");
			return new Dimension(((Number) res.get("width")).intValue(), ((Number) res.get("height")).intValue());
		});
	}

	/**
	 * Fetches the browser (outer window) position.
	 */
	public Point getBrowserPosition()
	{
		return withActivePage(page ->
		{
			Map<?, ?> res = (Map<?, ?>) page.evaluate("() => ({ x: window.screenX, y: window.screenY })");
			return new Point(((Number) res.get("x")).intValue(), ((Number) res.get("y")).intValue());
		});
	}

	/**
	 * Maximizes the browser window. Chromium based browsers are maximized using dev tools protocol, other
	 * cases fallback to resizing the view port to available screen size.
	 *
	 * @return true if maximized using browser protocol, false if view port was resized.
	 */
	@SuppressWarnings("unchecked")
	public boolean maximize()
	{
		return withActivePage(page ->
		{
			try
			{
				CDPSession cdpSession = context.newCDPSession(page);

				try
				{
					JsonObject windowInfo = cdpSession.send("Browser.getWindowForTarget");
					int windowId = windowInfo.get("windowId").getAsInt();

					JsonObject bounds = new JsonObject();
					bounds.addProperty("windowState", "maximized");

					JsonObject params = new JsonObject();
					params.addProperty("windowId", windowId);
					params.add("bounds", bounds);

					cdpSession.send("Browser.setWindowBounds", params);
					return true;
				}finally
				{
					cdpSession.detach();
				}
			}catch(RuntimeException ex)
			{
				logger.debug("Failed to maximize window using browser protocol. Falling back to viewport resize. Error: {}", "" + ex);
			}

			//resize view port to available screen size
			List<Number> screenSize = (List<Number>) page.evaluate("() => [window.screen.availWidth, window.screen.availHeight]");
			page.setViewportSize(screenSize.get(0).intValue(), screenSize.get(1).intValue());
			return false;
		});
	}

	// ---------------- Capture ----------------

	/**
	 * Takes png screenshot of the active page.
	 */
	public byte[] screenshot()
	{
		return withActivePage(page -> UiCaptureUtils.takeScreenshot(page));
	}

	/**
	 * Captures an MHTML snapshot of the active page.
	 */
	public String captureHtmlSnapshot()
	{
		return withActivePage(page -> UiCaptureUtils.captureHtmlSnapshot(page));
	}

	/**
	 * Extracts a compact HTML skeleton of the active page (main frame, including nested iframes and shadow DOM).
	 */
	public String extractHtmlSkeleton()
	{
		return withActivePage(page -> UiCaptureUtils.extractHtmlSkeleton(page.mainFrame()));
	}

	// ---------------- Cookies ----------------

	public List<CookieData> getCookies()
	{
		return browser.execute(() ->
		{
			List<CookieData> res = new ArrayList<>();

			for(Cookie cookie : context.cookies())
			{
				res.add(CookieData.from(cookie));
			}

			return res;
		});
	}

	public void addCookie(CookieData cookie)
	{
		browser.execute(() -> context.addCookies(Arrays.asList(cookie.toCookie())));
	}

	// ---------------- Dialogs ----------------

	/**
	 * Polls the dialog queue for specified time and fetches the first dialog from it. Waiting is done on caller
	 * thread, with brief browser event pumps.
	 *
	 * @param timeoutMillis max time to wait for the dialog
	 * @return next dialog in the queue. Null if no dialog appeared within specified time.
	 */
	public UiDialog pollDialog(long timeoutMillis)
	{
		long endTime = System.currentTimeMillis() + timeoutMillis;

		do
		{
			logger.debug("Waiting for browser dialog to appear..");

			//process pending playwright events (dialogs)
			pumpEvents();

			UiDialog dialog = dialogs.poll();

			if(dialog != null)
			{
				return dialog;
			}

			if(timeoutMillis <= 0)
			{
				break;
			}

			sleep(POLL_GAP_MILLIS);
		}while(System.currentTimeMillis() < endTime && !Thread.currentThread().isInterrupted());

		return null;
	}

	/**
	 * Checks if there is any dialog in the queue (handled by listener or not), which is yet to be fetched by dialog handlers.
	 */
	public boolean hasQueuedDialog()
	{
		pumpEvents();
		return !dialogs.isEmpty();
	}

	/**
	 * Checks if there is any dialog which is waiting to be handled.
	 */
	public boolean hasPendingDialog()
	{
		for(UiDialog dialog : dialogs)
		{
			if(!dialog.isResolved())
			{
				return true;
			}
		}

		return false;
	}

	// ---------------- Downloads ----------------

	/**
	 * Starts capturing downloads (of all the pages of this workspace), discarding earlier captured ones.
	 */
	public void startDownloadCapture()
	{
		downloads.clear();
		downloadCapture.set(true);
	}

	public void stopDownloadCapture()
	{
		downloadCapture.set(false);
		downloads.clear();
	}

	/**
	 * Waits (polling) for a download to be started after {@link #startDownloadCapture()} and saves it to specified folder.
	 *
	 * @param targetFolder folder in which downloaded file is saved
	 * @param timeoutMillis max time to wait for download to start
	 * @return saved file; null if no download was started within specified time
	 */
	public File awaitDownload(File targetFolder, long timeoutMillis)
	{
		long endTime = System.currentTimeMillis() + timeoutMillis;

		do
		{
			pumpEvents();

			Download download = downloads.poll();

			if(download != null)
			{
				return browser.execute(() ->
				{
					try
					{
						File targetFile = new File(targetFolder, download.suggestedFilename());
						download.saveAs(targetFile.toPath());
						return targetFile.getCanonicalFile();
					}catch(IOException ex)
					{
						throw new InvalidStateException("An error occurred while fetching cannoical path of downloaded file", ex);
					}
				});
			}

			sleep(POLL_GAP_MILLIS);
		}while(System.currentTimeMillis() < endTime && !Thread.currentThread().isInterrupted());

		return null;
	}

	// ---------------- Monitoring ----------------

	/**
	 * Starts network monitoring on this workspace's browser context.
	 * Caller must {@link NetworkMonitor#close()} when finished.
	 */
	public NetworkMonitor startNetworkMonitor()
	{
		return new NetworkMonitor(browser, context);
	}

	/**
	 * Starts xhr/fetch network capture on this workspace's browser context.
	 * Caller must {@link NetworkCapture#finish()} when finished to write the zip.
	 */
	public NetworkCapture startNetworkCapture()
	{
		return new NetworkCapture(browser, context);
	}

	/**
	 * Starts playwright tracing on this workspace's browser context. Only one active trace per context.
	 */
	public TraceCapture startTracing()
	{
		return new TraceCapture(browser, context);
	}

	/**
	 * Registers listeners for console messages and uncaught page errors, of all pages of this workspace.
	 *
	 * @param consoleSink receives (console message type, text)
	 * @param errorSink receives error text
	 * @return runnable which removes the registered listeners
	 */
	public Runnable addConsoleListener(BiConsumer<String, String> consoleSink, Consumer<String> errorSink)
	{
		Consumer<ConsoleMessage> consoleListener = message -> consoleSink.accept(message.type(), message.text());
		Consumer<WebError> errorListener = error -> errorSink.accept(error.error());

		browser.execute(() ->
		{
			context.onConsoleMessage(consoleListener);
			context.onWebError(errorListener);
		});

		return () ->
		{
			try
			{
				browser.execute(() ->
				{
					context.offConsoleMessage(consoleListener);
					context.offWebError(errorListener);
				});
			}catch(RuntimeException ex)
			{
				//context might have been closed already
				logger.debug("Failed to remove console listeners. Error: {}", "" + ex);
			}
		};
	}

	/**
	 * Waits for meaningful (non-polling) API network activity on this workspace's browser context
	 * to become idle. Known polling API URL regex patterns in {@code ignoredPollingApiPatterns}
	 * are excluded from the idle calculation.
	 * <p>
	 * Each pattern is a valid Java regex matched against the request URL without its query string
	 * (via {@link java.util.regex.Matcher#find()}). The pattern set is treated as immutable and is never modified.
	 * <p>
	 * After {@code recordTimeoutMillis}, any new API calls that start thereafter (and do not match
	 * the ignore patterns) are treated as newly identified polling APIs: they are not tracked for
	 * idle and are returned to the caller. In-flight APIs from before the record cutoff continue
	 * to count toward idle until they finish.
	 * <p>
	 * Waiting is done on the caller thread (sleep + brief event pump); the browser thread is held only for short probes.
	 *
	 * @param timeoutMillis max time to wait for smart network idle
	 * @param recordTimeoutMillis time after which newly started API traffic is collected as new
	 *        polling APIs; must be less than {@code timeoutMillis}
	 * @param ignoredPollingApiPatterns immutable set of polling API URL regex patterns to ignore;
	 *        may be {@code null} or empty
	 * @return newly identified polling API URLs that started after {@code recordTimeoutMillis}
	 *         (empty when none were found)
	 */
	public Set<String> waitForSmartNetworkIdle(long timeoutMillis, long recordTimeoutMillis,
			Set<String> ignoredPollingApiPatterns)
	{
		if(timeoutMillis <= 0)
		{
			throw new InvalidArgumentException("timeoutMillis must be greater than zero: {}", timeoutMillis);
		}

		if(recordTimeoutMillis < 0)
		{
			throw new InvalidArgumentException("recordTimeoutMillis must be zero or greater: {}", recordTimeoutMillis);
		}

		if(recordTimeoutMillis >= timeoutMillis)
		{
			throw new InvalidArgumentException(
					"recordTimeoutMillis ({}) must be less than timeoutMillis ({})",
					recordTimeoutMillis, timeoutMillis);
		}

		List<Pattern> ignoredPatterns = compilePollingApiPatterns(ignoredPollingApiPatterns);

		Set<String> newPollingApis = ConcurrentHashMap.newKeySet();
		Map<Request, String> trackedRequests = new ConcurrentHashMap<>();
		AtomicInteger activeCount = new AtomicInteger();
		AtomicBoolean recordingNewPolling = new AtomicBoolean(false);

		Consumer<Request> requestListener = request ->
		{
			if(!API_RESOURCE_TYPES.contains(request.resourceType()))
			{
				return;
			}

			String apiKey = apiUrlWithoutQuery(request.url());

			if(matchesIgnoredPollingApi(apiKey, ignoredPatterns))
			{
				return;
			}

			if(recordingNewPolling.get())
			{
				newPollingApis.add(apiKey);
				return;
			}

			trackedRequests.put(request, apiKey);
			activeCount.incrementAndGet();
		};

		Consumer<Request> requestDoneListener = request ->
		{
			if(trackedRequests.remove(request) != null)
			{
				activeCount.updateAndGet(current -> current > 0 ? current - 1 : 0);
			}
		};

		browser.execute(() ->
		{
			context.onRequest(requestListener);
			context.onRequestFinished(requestDoneListener);
			context.onRequestFailed(requestDoneListener);
		});

		try
		{
			long startTime = System.currentTimeMillis();
			long endTime = startTime + timeoutMillis;
			long recordAt = startTime + recordTimeoutMillis;
			long idleSince = -1;

			// Brief buffer so in-flight / just-triggered API traffic can register
			sleepAndPump(NETWORK_IDLE_QUIET_MILLIS);

			while(System.currentTimeMillis() < endTime && !Thread.currentThread().isInterrupted())
			{
				long now = System.currentTimeMillis();

				if(now >= recordAt)
				{
					recordingNewPolling.set(true);
				}

				if(activeCount.get() == 0)
				{
					if(idleSince < 0)
					{
						idleSince = now;
					}

					if((now - idleSince) >= NETWORK_IDLE_QUIET_MILLIS)
					{
						return new LinkedHashSet<>(newPollingApis);
					}
				}
				else
				{
					idleSince = -1;
				}

				sleepAndPump(POLL_GAP_MILLIS);
			}

			logger.debug("Timed out waiting for smart network idle after {} ms. New polling APIs: {}",
					timeoutMillis, newPollingApis);
			return new LinkedHashSet<>(newPollingApis);
		}finally
		{
			try
			{
				browser.execute(() ->
				{
					context.offRequest(requestListener);
					context.offRequestFinished(requestDoneListener);
					context.offRequestFailed(requestDoneListener);
				});
			}catch(Exception ex)
			{
				logger.debug("Ignoring error while unregistering smart network idle listeners. Error: {}",
						String.valueOf(ex));
			}
		}
	}

	/**
	 * Compiles polling API patterns as Java regexes (no custom syntax rewriting).
	 */
	private static List<Pattern> compilePollingApiPatterns(Set<String> patterns)
	{
		if(patterns == null || patterns.isEmpty())
		{
			return List.of();
		}

		List<Pattern> compiled = new ArrayList<>();

		for(String pattern : patterns)
		{
			if(StringUtils.isBlank(pattern))
			{
				continue;
			}

			compiled.add(Pattern.compile(pattern));
		}

		return List.copyOf(compiled);
	}

	/**
	 * Returns {@code true} when {@code url} matches any compiled ignored polling pattern.
	 */
	private static boolean matchesIgnoredPollingApi(String url, List<Pattern> ignoredPatterns)
	{
		for(Pattern pattern : ignoredPatterns)
		{
			if(pattern.matcher(url).find())
			{
				return true;
			}
		}

		return false;
	}

	/**
	 * Strips the query string so polling calls with rotating params collapse to one API key.
	 */
	private static String apiUrlWithoutQuery(String url)
	{
		int queryIdx = url.indexOf('?');
		return queryIdx >= 0 ? url.substring(0, queryIdx) : url;
	}

	// ---------------- Lifecycle ----------------

	private void closeQuietly()
	{
		try
		{
			close();
		}catch(Exception ex)
		{
			logger.debug("Ignoring error during failed-open cleanup: {}", String.valueOf(ex));
		}
	}

	/**
	 * Closes only the browser context of this workspace; the shared browser is left running.
	 */
	public void close()
	{
		if(closed)
		{
			return;
		}

		closed = true;

		try
		{
			browser.execute(() -> context.close());
		}catch(RuntimeException ex)
		{
			//ignore if context/browser is already closed
			logger.debug("Ignoring error while closing browser context: {}", String.valueOf(ex));
		}

		dialogs.clear();
		downloads.clear();
	}

	@Override
	public String toString()
	{
		return String.format("UiWorkspace[headless: %s, closed: %s]", headless, closed);
	}
}
