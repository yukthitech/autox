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
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import org.apache.commons.io.FileUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Request;
import com.microsoft.playwright.Response;
import com.yukthitech.utils.ZipUtils;
import com.yukthitech.utils.exceptions.InvalidStateException;

/**
 * Captures xhr/fetch network calls to a temp directory until {@link #finish()} is called.
 * <p>
 * Each call produces a JSON metadata file plus external raw body files. {@link #finish()}
 * finalizes unfinished calls ({@code apiEnded=false}), zips the directory, and deletes the
 * capture folder. The returned zip is owned by the caller.
 * 
 * @author akiran
 */
public class NetworkCapture
{
	private static Logger logger = LogManager.getLogger(NetworkCapture.class);

	private static final Set<String> API_RESOURCE_TYPES = Set.of("xhr", "fetch");

	private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

	/**
	 * In-memory metadata stub for one API call. Body bytes are flushed to disk and not retained.
	 */
	private static class CallRecord
	{
		private final String id;

		private final String method;

		private final String url;

		private final String resourceType;

		private final String startTime;

		private final Map<String, String> requestHeaders;

		private volatile String requestBodyFile;

		private volatile Integer status;

		private volatile String statusText;

		private volatile Map<String, String> responseHeaders;

		private volatile String responseBodyFile;

		private volatile String endTime;

		private volatile boolean apiEnded;

		private volatile String failureText;

		private volatile Response response;

		private final AtomicBoolean jsonWritten = new AtomicBoolean(false);

		CallRecord(String id, Request request)
		{
			this.id = id;
			this.method = request.method();
			this.url = request.url();
			this.resourceType = request.resourceType();
			this.startTime = Instant.now().toString();
			this.requestHeaders = new LinkedHashMap<>(request.allHeaders());
		}
	}

	private final PlaywrightBrowser browser;

	private final BrowserContext browserContext;

	private final File captureDir;

	private final Map<Request, CallRecord> callsByRequest = new ConcurrentHashMap<>();

	private final AtomicInteger sequence = new AtomicInteger();

	private final AtomicBoolean finished = new AtomicBoolean(false);

	private final Consumer<Request> requestListener = this::onRequest;

	private final Consumer<Response> responseListener = this::onResponse;

	private final Consumer<Request> requestFinishedListener = this::onRequestFinished;

	private final Consumer<Request> requestFailedListener = this::onRequestFailed;

	private volatile File zipFile;

	NetworkCapture(PlaywrightBrowser browser, BrowserContext browserContext)
	{
		this.browser = browser;
		this.browserContext = browserContext;

		try
		{
			this.captureDir = java.nio.file.Files.createTempDirectory("autox-network-capture-").toFile();
		}catch(Exception ex)
		{
			throw new InvalidStateException("Failed to create network capture temp directory", ex);
		}

		browser.execute(() ->
		{
			browserContext.onRequest(requestListener);
			browserContext.onResponse(responseListener);
			browserContext.onRequestFinished(requestFinishedListener);
			browserContext.onRequestFailed(requestFailedListener);
		});
	}

	private void onRequest(Request request)
	{
		if(finished.get() || !API_RESOURCE_TYPES.contains(request.resourceType()))
		{
			return;
		}

		String id = String.format("%05d", sequence.incrementAndGet());
		CallRecord record = new CallRecord(id, request);
		callsByRequest.put(request, record);

		try
		{
			byte[] postData = request.postDataBuffer();

			if(postData != null && postData.length > 0)
			{
				String bodyFileName = id + "-request.body";
				FileUtils.writeByteArrayToFile(new File(captureDir, bodyFileName), postData);
				record.requestBodyFile = bodyFileName;
			}
		}catch(Exception ex)
		{
			logger.debug("Failed to capture request body for {}. Error: {}", record.url, String.valueOf(ex));
		}
	}

	private void onResponse(Response response)
	{
		CallRecord record = callsByRequest.get(response.request());

		if(record == null)
		{
			return;
		}

		record.response = response;
		record.status = response.status();
		record.statusText = response.statusText();

		try
		{
			record.responseHeaders = new LinkedHashMap<>(response.allHeaders());
		}catch(Exception ex)
		{
			logger.debug("Failed to capture response headers for {}. Error: {}", record.url, String.valueOf(ex));
		}
	}

	private void onRequestFinished(Request request)
	{
		CallRecord record = callsByRequest.get(request);

		if(record == null || record.jsonWritten.get())
		{
			return;
		}

		captureResponseBody(record);
		record.endTime = Instant.now().toString();
		record.apiEnded = true;
		record.failureText = null;
		writeJson(record);
	}

	private void onRequestFailed(Request request)
	{
		CallRecord record = callsByRequest.get(request);

		if(record == null || record.jsonWritten.get())
		{
			return;
		}

		captureResponseBody(record);
		record.endTime = Instant.now().toString();
		record.apiEnded = true;
		record.failureText = request.failure();
		writeJson(record);
	}

	private void captureResponseBody(CallRecord record)
	{
		Response response = record.response;

		if(response == null)
		{
			return;
		}

		try
		{
			byte[] body = response.body();

			if(body != null)
			{
				String bodyFileName = record.id + "-response.body";
				FileUtils.writeByteArrayToFile(new File(captureDir, bodyFileName), body);
				record.responseBodyFile = bodyFileName;
			}
		}catch(Exception ex)
		{
			logger.debug("Failed to capture response body for {}. Error: {}", record.url, String.valueOf(ex));
		}
	}

	private void writeJson(CallRecord record)
	{
		if(!record.jsonWritten.compareAndSet(false, true))
		{
			return;
		}

		Map<String, Object> json = new LinkedHashMap<>();
		json.put("method", record.method);
		json.put("url", record.url);
		json.put("resourceType", record.resourceType);
		json.put("startTime", record.startTime);
		json.put("endTime", record.endTime);
		json.put("apiEnded", record.apiEnded);
		json.put("failureText", record.failureText);
		json.put("requestHeaders", record.requestHeaders);
		json.put("requestBodyFile", record.requestBodyFile);
		json.put("status", record.status);
		json.put("statusText", record.statusText);
		json.put("responseHeaders", record.responseHeaders);
		json.put("responseBodyFile", record.responseBodyFile);

		try
		{
			OBJECT_MAPPER.writerWithDefaultPrettyPrinter()
					.writeValue(new File(captureDir, record.id + ".json"), json);
		}catch(Exception ex)
		{
			logger.warn("Failed to write network capture JSON for {}. Error: {}", record.url, String.valueOf(ex));
			record.jsonWritten.set(false);
		}

		record.response = null;
	}

	/**
	 * Stops capture, finalizes unfinished calls, zips output, and deletes the capture directory.
	 * Idempotent: subsequent calls return the same zip without re-finalizing.
	 *
	 * @return zip file containing per-call JSON and body files
	 */
	public File finish()
	{
		if(!finished.compareAndSet(false, true))
		{
			return zipFile;
		}

		unregisterListeners();

		for(CallRecord record : callsByRequest.values())
		{
			if(record.jsonWritten.get())
			{
				continue;
			}

			record.endTime = null;
			record.apiEnded = false;
			writeJson(record);
		}

		File tempZip = null;

		try
		{
			tempZip = File.createTempFile("autox-network-", ".zip");

			if(tempZip.exists())
			{
				tempZip.delete();
			}

			ZipUtils.zipDirectory(captureDir, tempZip);
			this.zipFile = tempZip;
			return tempZip;
		}catch(Exception ex)
		{
			if(tempZip != null && tempZip.exists())
			{
				tempZip.delete();
			}

			throw new InvalidStateException("Failed to finalize network capture zip", ex);
		}finally
		{
			try
			{
				FileUtils.deleteDirectory(captureDir);
			}catch(Exception ex)
			{
				logger.debug("Failed to delete network capture temp dir {}. Error: {}",
						captureDir, String.valueOf(ex));
			}
		}
	}

	private void unregisterListeners()
	{
		try
		{
			browser.execute(() ->
			{
				browserContext.offRequest(requestListener);
				browserContext.offResponse(responseListener);
				browserContext.offRequestFinished(requestFinishedListener);
				browserContext.offRequestFailed(requestFailedListener);
			});
		}catch(Exception ex)
		{
			logger.debug("Ignoring error while unregistering network capture listeners. Error: {}",
					String.valueOf(ex));
		}
	}

	/**
	 * Zip after a successful {@link #finish()}; {@code null} before finish or if finish has not succeeded.
	 */
	public File getZipFile()
	{
		return zipFile;
	}
}
