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

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import com.yukthitech.utils.exceptions.InvalidArgumentException;
import com.yukthitech.utils.exceptions.InvalidStateException;

/**
 * One pooled Playwright + Browser bound to a dedicated thread. All Playwright API for this
 * browser (and its contexts) must go through {@link #execute(Supplier)}.
 */
final class PlaywrightBrowser
{
	private static final Logger logger = LogManager.getLogger(PlaywrightBrowser.class);

	private static final AtomicInteger THREAD_SEQ = new AtomicInteger();

	private final LaunchSpec launchSpec;

	private final ExecutorService worker;

	private volatile Thread workerThread;

	private Playwright playwright;

	private Browser browser;

	private volatile boolean closed;

	PlaywrightBrowser(LaunchSpec launchSpec)
	{
		this.launchSpec = launchSpec;

		this.worker = Executors.newSingleThreadExecutor(new ThreadFactory()
		{
			@Override
			public Thread newThread(Runnable r)
			{
				Thread t = new Thread(r, "autox-playwright-browser-" + THREAD_SEQ.incrementAndGet());
				t.setDaemon(true);
				return t;
			}
		});

		try
		{
			execute(() ->
			{
				playwright = Playwright.create();
				BrowserType browserType = resolveBrowserType(playwright, launchSpec.getBrowserType());

				BrowserType.LaunchOptions options = new BrowserType.LaunchOptions()
						.setHeadless(launchSpec.isHeadless())
						.setArgs(launchSpec.getArgs());

				if(launchSpec.getChannel() != null)
				{
					options.setChannel(launchSpec.getChannel());
				}

				if(launchSpec.getSlowMo() > 0)
				{
					options.setSlowMo(launchSpec.getSlowMo());
				}

				browser = browserType.launch(options);
				logger.info("Launched Playwright browser for {}", launchSpec);
				return null;
			});
		}catch(RuntimeException ex)
		{
			closeQuietly();
			throw ex;
		}
	}

	LaunchSpec getLaunchSpec()
	{
		return launchSpec;
	}

	BrowserContext newContext(boolean headless, double actionTimeoutMillis)
	{
		return execute(() ->
		{
			ensureOpen();
			Browser.NewContextOptions contextOptions = new Browser.NewContextOptions().setAcceptDownloads(true);

			if(!headless)
			{
				contextOptions.setViewportSize(null);
			}

			BrowserContext context = browser.newContext(contextOptions);
			context.setDefaultTimeout(actionTimeoutMillis);
			context.setDefaultNavigationTimeout(actionTimeoutMillis);
			return context;
		});
	}

	<T> T execute(Supplier<T> action)
	{
		ensureOpen();

		Thread current = Thread.currentThread();

		if(workerThread != null && current == workerThread)
		{
			return action.get();
		}

		Future<T> future = worker.submit(new Callable<T>()
		{
			@Override
			public T call()
			{
				workerThread = Thread.currentThread();
				return action.get();
			}
		});

		try
		{
			return future.get();
		}catch(InterruptedException ex)
		{
			Thread.currentThread().interrupt();
			throw new InvalidStateException("Interrupted while executing on Playwright browser thread", ex);
		}catch(ExecutionException ex)
		{
			Throwable cause = ex.getCause();

			if(cause instanceof RuntimeException)
			{
				throw (RuntimeException) cause;
			}

			if(cause instanceof Error)
			{
				throw (Error) cause;
			}

			throw new InvalidStateException("Playwright browser thread execution failed", cause);
		}
	}

	void execute(Runnable action)
	{
		execute(() ->
		{
			action.run();
			return null;
		});
	}

	synchronized void close()
	{
		if(closed)
		{
			return;
		}

		closed = true;

		try
		{
			if(!worker.isShutdown())
			{
				Future<?> shutdown = worker.submit(() ->
				{
					workerThread = Thread.currentThread();

					try
					{
						if(browser != null)
						{
							browser.close();
						}
					}catch(RuntimeException ex)
					{
						logger.debug("Ignoring error while closing browser: {}", String.valueOf(ex));
					}

					try
					{
						if(playwright != null)
						{
							playwright.close();
						}
					}catch(RuntimeException ex)
					{
						logger.debug("Ignoring error while closing playwright: {}", String.valueOf(ex));
					}

					return null;
				});

				try
				{
					shutdown.get(60, TimeUnit.SECONDS);
				}catch(Exception ex)
				{
					logger.warn("Error while shutting down Playwright browser", ex);
				}
			}
		}finally
		{
			worker.shutdownNow();

			try
			{
				worker.awaitTermination(15, TimeUnit.SECONDS);
			}catch(InterruptedException ex)
			{
				Thread.currentThread().interrupt();
			}
		}
	}

	private void closeQuietly()
	{
		try
		{
			close();
		}catch(Exception ex)
		{
			logger.debug("Ignoring error during failed-launch cleanup: {}", String.valueOf(ex));
		}
	}

	private void ensureOpen()
	{
		if(closed)
		{
			throw new InvalidStateException("PlaywrightBrowser is already closed");
		}
	}

	private static BrowserType resolveBrowserType(Playwright playwright, String type)
	{
		switch(type)
		{
			case PlaywrightDriverConfig.BROWSER_FIREFOX:
				return playwright.firefox();
			case PlaywrightDriverConfig.BROWSER_WEBKIT:
				return playwright.webkit();
			case PlaywrightDriverConfig.BROWSER_CHROMIUM:
				return playwright.chromium();
			default:
				throw new InvalidArgumentException("Invalid browser type specified: {}", type);
		}
	}
}
