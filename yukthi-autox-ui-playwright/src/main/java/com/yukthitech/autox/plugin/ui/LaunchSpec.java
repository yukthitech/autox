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
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import org.apache.commons.lang3.StringUtils;

import com.yukthitech.utils.exceptions.InvalidArgumentException;

/**
 * Immutable launch fingerprint for a pooled {@link PlaywrightBrowser}.
 * Does not include user-data-dir (unsupported in the shared-browser model).
 */
public final class LaunchSpec
{
	private final String browserType;

	private final String channel;

	private final boolean headless;

	private final List<String> args;

	private final double slowMo;

	public LaunchSpec(String browserType, String channel, boolean headless, List<String> args, double slowMo)
	{
		this.browserType = StringUtils.isBlank(browserType)
				? PlaywrightDriverConfig.BROWSER_CHROMIUM
				: browserType.trim().toLowerCase();
		this.channel = StringUtils.isBlank(channel) ? null : channel.trim();
		this.headless = headless;
		this.args = args == null || args.isEmpty()
				? List.of()
				: Collections.unmodifiableList(new ArrayList<>(args));
		this.slowMo = slowMo;
	}

	public static LaunchSpec fromDriverConfig(PlaywrightDriverConfig config)
	{
		if(config == null)
		{
			throw new InvalidArgumentException("Driver config cannot be null");
		}

		return new LaunchSpec(
				config.getBrowserType(),
				config.getChannel(),
				config.isHeadless(),
				config.getExtraArgumentList(),
				config.getSlowMo());
	}

	public String getBrowserType()
	{
		return browserType;
	}

	public String getChannel()
	{
		return channel;
	}

	public boolean isHeadless()
	{
		return headless;
	}

	public List<String> getArgs()
	{
		return args;
	}

	public double getSlowMo()
	{
		return slowMo;
	}

	@Override
	public boolean equals(Object obj)
	{
		if(this == obj)
		{
			return true;
		}

		if(!(obj instanceof LaunchSpec))
		{
			return false;
		}

		LaunchSpec other = (LaunchSpec) obj;
		return headless == other.headless
				&& Double.compare(slowMo, other.slowMo) == 0
				&& Objects.equals(browserType, other.browserType)
				&& Objects.equals(channel, other.channel)
				&& Objects.equals(args, other.args);
	}

	@Override
	public int hashCode()
	{
		return Objects.hash(browserType, channel, headless, args, slowMo);
	}

	@Override
	public String toString()
	{
		return "LaunchSpec[browserType=" + browserType
				+ ", channel=" + channel
				+ ", headless=" + headless
				+ ", args=" + args
				+ ", slowMo=" + slowMo + "]";
	}
}
