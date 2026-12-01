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

import org.testng.Assert;
import org.testng.annotations.Test;

/**
 * Verifies process-level browser pool warmup is idempotent and reused by openWorkspace.
 */
public class TPlaywrightManagerWarmup
{
	@Test
	public void testWarmupIsIdempotentAndReusedByOpenWorkspace()
	{
		PlaywrightDriverConfig config = new PlaywrightDriverConfig();
		config.setName("warmupChrome");
		config.setBrowserType(PlaywrightDriverConfig.BROWSER_CHROMIUM);
		config.setHeadless(true);
		// distinct launch fingerprint so this test does not depend on other suites' pools
		config.setExtraArguments("--disable-extensions");

		PlaywrightManager manager = PlaywrightManager.getInstance();
		LaunchSpec spec = LaunchSpec.fromDriverConfig(config);

		manager.warmup(config);

		Object poolAfterFirst = manager.getPoolIdentity(spec);
		Assert.assertNotNull(poolAfterFirst, "Warmup should create a browser pool");
		Assert.assertTrue(manager.getPoolSize(spec) >= 1, "Warm pool should contain at least one browser");

		manager.warmup(config);
		Assert.assertSame(manager.getPoolIdentity(spec), poolAfterFirst, "Second warmup must reuse the same pool");

		UiWorkspace workspace = manager.openWorkspace(config, 1000, null);

		try
		{
			Assert.assertSame(manager.getPoolIdentity(spec), poolAfterFirst,
					"openWorkspace must reuse the already-warmed pool");
			Assert.assertFalse(workspace.isClosed());
		}finally
		{
			workspace.close();
		}
	}

	@Test
	public void testPluginWarmupUsesActiveDriver() throws Exception
	{
		PlaywrightDriverConfig config = new PlaywrightDriverConfig();
		config.setName("pluginWarmChrome");
		config.setDefault(true);
		config.setBrowserType(PlaywrightDriverConfig.BROWSER_CHROMIUM);
		config.setHeadless(true);
		config.setExtraArguments("--disable-extensions,--mute-audio");

		PlaywrightPlugin plugin = new PlaywrightPlugin();
		plugin.setBaseUrl("http://localhost");
		plugin.addDriver(config);

		plugin.warmup();

		LaunchSpec spec = LaunchSpec.fromDriverConfig(config);
		PlaywrightManager manager = PlaywrightManager.getInstance();
		Object pool = manager.getPoolIdentity(spec);
		Assert.assertNotNull(pool);

		plugin.initialize(new PlaywrightPluginArgs());
		Assert.assertSame(manager.getPoolIdentity(spec), pool, "initialize() warmup must be idempotent");
	}
}
