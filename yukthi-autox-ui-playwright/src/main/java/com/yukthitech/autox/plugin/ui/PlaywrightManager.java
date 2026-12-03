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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.yukthitech.utils.exceptions.InvalidArgumentException;
import com.yukthitech.utils.exceptions.InvalidStateException;

/**
 * Process-scoped pool of warm {@link PlaywrightBrowser} instances. Workspaces are created via
 * round-robin across the pool for a given {@link LaunchSpec}.
 */
public final class PlaywrightManager
{
	private static final Logger logger = LogManager.getLogger(PlaywrightManager.class);

	/**
	 * System property controlling browser pool size per launch fingerprint. Default: 1.
	 */
	public static final String PROP_BROWSER_POOL_SIZE = "autox.playwright.browserPoolSize";

	private static final PlaywrightManager INSTANCE = new PlaywrightManager();

	private final Map<LaunchSpec, BrowserPool> pools = new ConcurrentHashMap<>();

	private volatile boolean shutdown;

	private PlaywrightManager()
	{
		Runtime.getRuntime().addShutdownHook(new Thread(() ->
		{
			try
			{
				shutdown();
			}catch(Exception ex)
			{
				logger.warn("Error while shutting down PlaywrightManager on JVM exit", ex);
			}
		}, "autox-playwright-manager-shutdown"));
	}

	public static PlaywrightManager getInstance()
	{
		return INSTANCE;
	}

	/**
	 * Eagerly creates (or reuses) the browser pool for the given driver launch fingerprint.
	 * Does not open a {@link UiWorkspace} / browser context. Safe to call multiple times and
	 * concurrently with {@link #openWorkspace}.
	 *
	 * @param driverConfig driver whose {@link LaunchSpec} pool should be warmed
	 */
	public void warmup(PlaywrightDriverConfig driverConfig)
	{
		ensureOpen();

		if(driverConfig == null)
		{
			throw new InvalidArgumentException("Driver config cannot be null");
		}

		LaunchSpec launchSpec = LaunchSpec.fromDriverConfig(driverConfig);
		pools.computeIfAbsent(launchSpec, spec -> new BrowserPool(spec, resolvePoolSize()));
		logger.info("Playwright browser pool warmed for {}", launchSpec);
	}

	/**
	 * Opens a new isolated {@link UiWorkspace} on a round-robin browser from the pool.
	 */
	public UiWorkspace openWorkspace(PlaywrightDriverConfig driverConfig, double actionTimeoutMillis,
			String defaultPage)
	{
		ensureOpen();

		if(actionTimeoutMillis <= 0)
		{
			throw new InvalidArgumentException("actionTimeoutMillis must be greater than zero: {}", actionTimeoutMillis);
		}

		LaunchSpec launchSpec = LaunchSpec.fromDriverConfig(driverConfig);
		BrowserPool pool = pools.computeIfAbsent(launchSpec, spec -> new BrowserPool(spec, resolvePoolSize()));
		PlaywrightBrowser browser = pool.next();
		return new UiWorkspace(browser, driverConfig.isHeadless(), actionTimeoutMillis, defaultPage);
	}

	/**
	 * Package-visible for tests: pool identity for {@code launchSpec}, or {@code null}.
	 */
	Object getPoolIdentity(LaunchSpec launchSpec)
	{
		return pools.get(launchSpec);
	}

	/**
	 * Package-visible for tests: number of browsers in the pool for {@code launchSpec}, or {@code 0}.
	 */
	int getPoolSize(LaunchSpec launchSpec)
	{
		BrowserPool pool = pools.get(launchSpec);
		return pool == null ? 0 : pool.size();
	}

	public synchronized void shutdown()
	{
		if(shutdown)
		{
			return;
		}

		shutdown = true;

		for(BrowserPool pool : pools.values())
		{
			pool.close();
		}

		pools.clear();
		logger.info("PlaywrightManager shutdown complete");
	}

	private void ensureOpen()
	{
		if(shutdown)
		{
			throw new InvalidStateException("PlaywrightManager has been shut down");
		}
	}

	private static int resolvePoolSize()
	{
		String raw = System.getProperty(PROP_BROWSER_POOL_SIZE, "1");

		try
		{
			int size = Integer.parseInt(raw.trim());

			if(size < 1)
			{
				throw new InvalidArgumentException(
						"Invalid {} value '{}': must be >= 1", PROP_BROWSER_POOL_SIZE, raw);
			}

			return size;
		}catch(NumberFormatException ex)
		{
			throw new InvalidArgumentException(
					"Invalid {} value '{}': must be an integer", PROP_BROWSER_POOL_SIZE, raw, ex);
		}
	}

	private static final class BrowserPool
	{
		private final List<PlaywrightBrowser> browsers = new ArrayList<>();

		private final AtomicInteger cursor = new AtomicInteger();

		BrowserPool(LaunchSpec launchSpec, int size)
		{
			logger.info("Creating Playwright browser pool size={} for {}", size, launchSpec);
			long startMillis = System.currentTimeMillis();

			try
			{
				for(int i = 0; i < size; i++)
				{
					browsers.add(new PlaywrightBrowser(launchSpec));
				}

				for(PlaywrightBrowser browser : browsers)
				{
					browser.awaitReady();
				}

				logger.info("Playwright browser pool ready size={} for {} in {} ms",
						size, launchSpec, System.currentTimeMillis() - startMillis);
			}catch(RuntimeException ex)
			{
				// roll back any browsers already launched so a failed pool create leaves none orphaned
				close();
				throw ex;
			}catch(Error err)
			{
				close();
				throw err;
			}
		}

		int size()
		{
			return browsers.size();
		}

		PlaywrightBrowser next()
		{
			int index = Math.floorMod(cursor.getAndIncrement(), browsers.size());
			return browsers.get(index);
		}

		void close()
		{
			for(PlaywrightBrowser browser : browsers)
			{
				try
				{
					browser.close();
				}catch(Exception ex)
				{
					logger.warn("Error while closing pooled PlaywrightBrowser", ex);
				}
			}

			browsers.clear();
		}
	}
}
