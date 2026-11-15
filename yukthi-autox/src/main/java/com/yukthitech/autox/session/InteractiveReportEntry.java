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

import org.apache.commons.lang3.StringUtils;

import com.yukthitech.autox.test.IEntryPoint;

/**
 * Named executable used for interactive session / invocation report sections.
 * Names are sanitized for report log URLs (no spaces / {@code #} / other special chars).
 */
public final class InteractiveReportEntry implements IEntryPoint
{
	/**
	 * Report log prefix matching HTML links: {@code ts_} suite, {@code tc_} test-case style.
	 */
	public static final String CODE_SUITE = "ts";
	
	public static final String CODE_TESTCASE = "tc";
	
	public static final String CODE_SESSION = "sess";
	
	private final String code;
	
	private final String name;
	
	private final String description;
	
	public InteractiveReportEntry(String code, String name, String description)
	{
		this.code = code != null ? code : CODE_SESSION;
		this.name = toReportSafeName(name);
		this.description = StringUtils.isNotBlank(description) ? description : this.name;
	}
	
	/**
	 * Converts a display/base name into a report-safe token for log file / query links.
	 */
	public static String toReportSafeName(String raw)
	{
		if(StringUtils.isBlank(raw))
		{
			return "unnamed";
		}
		
		String safe = raw.trim().replaceAll("[^a-zA-Z0-9._-]+", "-");
		safe = safe.replaceAll("^-+|-+$", "");
		return StringUtils.isBlank(safe) ? "unnamed" : safe;
	}
	
	public String getCode()
	{
		return code;
	}
	
	public String getName()
	{
		return name;
	}
	
	public String getDescription()
	{
		return description;
	}
	
	@Override
	public String toText()
	{
		return name;
	}
}
