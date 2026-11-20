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
package com.yukthitech.autox.plugin.ui.common;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import org.apache.commons.io.IOUtils;
import org.jcodec.common.logging.Logger;

import com.google.gson.JsonObject;
import com.microsoft.playwright.CDPSession;
import com.microsoft.playwright.ElementHandle;
import com.microsoft.playwright.Frame;
import com.microsoft.playwright.Page;
import com.yukthitech.utils.exceptions.InvalidStateException;

/**
 * Shared Playwright page capture helpers (PNG screenshot, MHTML snapshot, HTML skeleton).
 * Does not write report log files.
 *
 * @author akranthikiran
 */
public final class UiCaptureUtils
{
	private static final String HTML_SKELETON_SERIALIZER_RESOURCE = "/js/html-skeleton-serializer.js";
	
	private static final String FRAME_KEY_SCRIPT = "el => el.id || el.name || el.getAttribute('src')";
	
	private static final String HTML_SKELETON_SERIALIZER_SCRIPT;
	
	static
	{
		try(InputStream is = UiCaptureUtils.class.getResourceAsStream(HTML_SKELETON_SERIALIZER_RESOURCE))
		{
			if(is == null)
			{
				throw new InvalidStateException("Missing classpath resource: {}", HTML_SKELETON_SERIALIZER_RESOURCE);
			}
			
			HTML_SKELETON_SERIALIZER_SCRIPT = IOUtils.toString(is, StandardCharsets.UTF_8);
		}catch(InvalidStateException ex)
		{
			throw ex;
		}catch(Exception ex)
		{
			throw new InvalidStateException("Failed to load HTML skeleton serializer script from {}",
					HTML_SKELETON_SERIALIZER_RESOURCE, ex);
		}
	}
	
	private UiCaptureUtils()
	{
	}
	
	/**
	 * Takes a PNG screenshot of the given page.
	 *
	 * @param page active page
	 * @return png image bytes
	 */
	public static byte[] takeScreenshot(Page page)
	{
		return page.screenshot();
	}
	
	/**
	 * Captures an MHTML snapshot of the given page via CDP {@code Page.captureSnapshot}.
	 *
	 * @param page active page
	 * @return MHTML content
	 * @throws InvalidStateException if CDP capture is not supported or fails
	 */
	public static String captureHtmlSnapshot(Page page)
	{
		CDPSession cdpSession = null;
		
		try
		{
			cdpSession = page.context().newCDPSession(page);
			JsonObject result = cdpSession.send("Page.captureSnapshot", null);
			return result.get("data").getAsString();
		}catch(Exception ex)
		{
			throw new InvalidStateException(
					"Snapshot could not be taken. CDP based MHTML capture is not supported or failed for the current browser",
					ex);
		}finally
		{
			if(cdpSession != null)
			{
				try
				{
					cdpSession.detach();
				}catch(Exception ex)
				{
					// ignore detach failures
				}
			}
		}
	}
	
	/**
	 * Extracts a compact HTML skeleton of the given frame (including nested iframes and shadow DOM)
	 * suitable for LLM DOM / locator analysis.
	 *
	 * @param frame frame to serialize (typically the page main frame)
	 * @return unified nested HTML skeleton string
	 */
	public static String extractHtmlSkeleton(Frame frame)
	{
		Map<String, String> childFrameMap = new HashMap<>();
		
		for(Frame child : frame.childFrames())
		{
			String childSkeleton = extractHtmlSkeleton(child);
			
			try
			{
				ElementHandle frameElement = child.frameElement();
				
				try
				{
					Object frameKeyObj = frameElement.evaluate(FRAME_KEY_SCRIPT);
					String frameKey = frameKeyObj != null ? frameKeyObj.toString() : null;
					
					if(frameKey != null && !frameKey.isEmpty())
					{
						childFrameMap.put(frameKey, childSkeleton);
					}
					else
					{
						Logger.warn("Frame key is null or empty for child frame: {}", child.url());
					}
				}finally
				{
					frameElement.dispose();
				}
			}catch(Exception ex)
			{
				// Guard against detached frames or cross-origin timing issues
			}
		}
		
		try
		{
			Object result = frame.evaluate(HTML_SKELETON_SERIALIZER_SCRIPT, childFrameMap);
			return result != null ? result.toString() : "";
		}catch(Exception ex)
		{
			return "<!-- Frame evaluation failed -->";
		}
	}
}
