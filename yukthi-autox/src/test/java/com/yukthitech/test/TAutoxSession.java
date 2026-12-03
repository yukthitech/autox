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
package com.yukthitech.test;

import java.io.File;
import java.nio.charset.Charset;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.testng.Assert;
import org.testng.annotations.Test;

import com.yukthitech.autox.common.ContentStream;
import com.yukthitech.autox.context.AutomationContext;
import com.yukthitech.autox.event.AutomationEventManager;
import com.yukthitech.autox.plugin.ui.PlaywrightPlugin;
import com.yukthitech.autox.plugin.ui.PlaywrightPluginSession;
import com.yukthitech.autox.session.AutoxSession;
import com.yukthitech.autox.session.IPluginSessionHandle;
import com.yukthitech.autox.test.Function;
import com.yukthitech.utils.exceptions.InvalidArgumentException;
import com.yukthitech.utils.exceptions.InvalidStateException;

/**
 * Embed session API: interactive start → loadXml / runFunction / executeSteps / plugin handle.
 */
public class TAutoxSession extends BaseTestCases
{
	private static final File APP_CONFIG = new File("./src/test/resources/app-configuration.xml");
	
	private static String[] sessionArgs(String reportFolder)
	{
		return new String[] {
				"-rf", reportFolder,
				"-prop", "./src/test/resources/app.properties",
				"-rod", "true",
				"-flmt", "./src/test/resources/test-suites"
		};
	}
	
	private static String[] sessionArgsWithoutReportFolder()
	{
		return new String[] {
				"-prop", "./src/test/resources/app.properties",
				"-rod", "true",
				"-flmt", "./src/test/resources/test-suites"
		};
	}
	
	@Test
	public void testRunFunctionMultipleTimesAndRestart() throws Exception
	{
		Map<String, Object> params = new HashMap<>();
		params.put("a", 10);
		params.put("b", 20);
		
		try (AutoxSession session = AutoxSession.startInteractive(ContentStream.fromFile(APP_CONFIG), sessionArgs("./output/session-api-1")))
		{
			session.loadTestSuiteFiles();
			
			Assert.assertNull(session.runFunction("sumWithoutReturn", params));
			
			params.put("a", 5);
			params.put("b", 7);
			Assert.assertNull(session.runFunction("sumWithoutReturn", params));
			
			session.loadTestSuiteFiles();
			
			Assert.assertNotNull(session.getAutomationContext());
			// Interactive host is not ThreadLocal-bound; access context only via AutoxSession
			Assert.assertNull(AutomationContext.getInstance());
			Assert.assertNotNull(session.getAutomationContext().getGlobalFunction("sumWithoutReturn"));
			Assert.assertTrue(session.isInteractive());
		}
		
		Assert.assertNull(AutomationContext.getInstance());
		
		try (AutoxSession session = AutoxSession.startInteractive(ContentStream.fromFile(APP_CONFIG), sessionArgs("./output/session-api-2")))
		{
			session.loadTestSuiteFiles();
			Assert.assertNull(session.runFunction("sumWithoutReturn", params));
			Assert.assertNull(AutomationContext.getInstance());
		}
		
		Assert.assertNull(AutomationContext.getInstance());
	}
	
	@Test
	public void testUnknownFunctionAndClosedSession() throws Exception
	{
		AutoxSession session = AutoxSession.startInteractive(ContentStream.fromFile(APP_CONFIG), sessionArgs("./output/session-api-err"));
		
		try
		{
			session.loadTestSuiteFiles();
			
			try
			{
				session.runFunction("noSuchFunctionExists");
				Assert.fail("Expected InvalidArgumentException");
			}catch(InvalidArgumentException ex)
			{
				Assert.assertTrue(ex.getMessage().contains("noSuchFunctionExists"));
			}
		}finally
		{
			session.close();
		}
		
		try
		{
			session.runFunction("sumWithoutReturn");
			Assert.fail("Expected InvalidStateException for closed session");
		}catch(InvalidStateException ex)
		{
			Assert.assertTrue(ex.getMessage().contains("closed"));
		}
	}
	
	@Test
	public void testSingleActiveSessionGuard() throws Exception
	{
		AutoxSession session = AutoxSession.startInteractive(ContentStream.fromFile(APP_CONFIG), sessionArgs("./output/session-api-guard"));
		
		try
		{
			try
			{
				AutoxSession.startInteractive(ContentStream.fromFile(APP_CONFIG), sessionArgs("./output/session-api-guard-2"));
				Assert.fail("Expected InvalidStateException for second start");
			}catch(InvalidStateException ex)
			{
				Assert.assertTrue(ex.getMessage().contains("already active"));
			}
		}finally
		{
			session.close();
		}
	}
	
	@Test
	public void testLoadXmlWithSourceNameAndRunFunction() throws Exception
	{
		String xml =
				"<testData xmlns:s=\"http://autox.yukthitech.com/steps\">\n"
				+ "  <function name=\"sessionLoadXmlSum\">\n"
				+ "    <s:set expression=\"sumResult\" value=\"expr: param.a + param.b | int: $\"/>\n"
				+ "  </function>\n"
				+ "</testData>";
		
		String sourceName = "host:session-load-xml.xml";
		
		try (AutoxSession session = AutoxSession.startInteractive(ContentStream.fromFile(APP_CONFIG), sessionArgs("./output/session-load-xml")))
		{
			session.loadXml(ContentStream.fromString(xml, sourceName));
			
			Function function = session.getAutomationContext().getGlobalFunction("sessionLoadXmlSum");
			Assert.assertNotNull(function);
			Assert.assertTrue(function.getLocation().getPath().contains("session-load-xml.xml"));
			Assert.assertTrue(function.getLocation().getName().contains("session-load-xml.xml"));
			
			Map<String, Object> params = new HashMap<>();
			params.put("a", 3);
			params.put("b", 4);
			Assert.assertNull(session.runFunction("sessionLoadXmlSum", params));
			
			try
			{
				ContentStream.fromString(xml, "  ");
				Assert.fail("Expected InvalidArgumentException for blank sourceName");
			}catch(InvalidArgumentException ex)
			{
				Assert.assertTrue(ex.getMessage().contains("sourceName"));
			}
		}
	}
	
	@Test
	public void testExecuteStepsDynamicSource() throws Exception
	{
		try (AutoxSession session = AutoxSession.startInteractive(ContentStream.fromFile(APP_CONFIG), sessionArgs("./output/session-execute-steps")))
		{
			session.executeSteps("<s:log message=\"hello from session executeSteps\"/>");
			
			session.executeSteps(
					"<function name=\"sessionDynFunc\">"
					+ "<s:return value=\"string: ok\"/>"
					+ "</function>");
			
			Function dynFunc = session.getAutomationContext().getGlobalFunction("sessionDynFunc");
			Assert.assertNotNull(dynFunc);
			Assert.assertNotNull(dynFunc.getLocation());
			Assert.assertTrue(dynFunc.getLocation().getName().startsWith("interactive-steps-"));
			
			Assert.assertEquals(session.runFunction("sessionDynFunc"), "ok");
		}
	}
	
	@Test
	public void testExecuteStepsUnknownFreeMarkerMethodThrows() throws Exception
	{
		try (AutoxSession session = AutoxSession.startInteractive(ContentStream.fromFile(APP_CONFIG),
				sessionArgs("./output/session-execute-steps-fm-err")))
		{
			try
			{
				session.executeSteps("<s:log message=\"hello ${doesNotExistMethod()}\"/>");
				Assert.fail("Expected exception for unknown FreeMarker method");
			}catch(InvalidStateException ex)
			{
				Assert.assertTrue(ex.getMessage().contains("processing template")
						|| ex.getMessage().contains("doesNotExistMethod"),
						"Unexpected message: " + ex.getMessage());
			}
		}
	}
	
	@Test
	public void testDefaultSessionRejectsInteractiveApis() throws Exception
	{
		try (AutoxSession session = AutoxSession.start(ContentStream.fromFile(APP_CONFIG),
				sessionArgs("./output/session-default-guard"), new AutomationEventManager()))
		{
			Assert.assertFalse(session.isInteractive());
			
			try
			{
				session.executeSteps("<s:log message=\"nope\"/>");
				Assert.fail("Expected InvalidStateException");
			}catch(InvalidStateException ex)
			{
				Assert.assertTrue(ex.getMessage().contains("interactive"));
			}
			
			try
			{
				session.runFunction("anything");
				Assert.fail("Expected InvalidStateException");
			}catch(InvalidStateException ex)
			{
				Assert.assertTrue(ex.getMessage().contains("interactive"));
			}
			
			try
			{
				session.getPluginSession(PlaywrightPlugin.class);
				Assert.fail("Expected InvalidStateException");
			}catch(InvalidStateException ex)
			{
				Assert.assertTrue(ex.getMessage().contains("interactive"));
			}
		}
	}
	
	@Test
	public void testGetPluginSessionClosedInteractiveSession() throws Exception
	{
		AutoxSession session = AutoxSession.startInteractive(ContentStream.fromFile(APP_CONFIG),
				sessionArgs("./output/session-plugin-session"));
		session.close();
		
		try
		{
			session.getPluginSession(PlaywrightPlugin.class);
			Assert.fail("Expected InvalidStateException for closed session");
		}catch(InvalidStateException ex)
		{
			Assert.assertTrue(ex.getMessage().contains("closed"));
		}
	}
	
	/**
	 * Extracts a compact HTML skeleton via the interactive Playwright session against local HTML
	 * (including iframe content and open shadow DOM).
	 */
	@Test
	public void testExtractHtmlSkeleton() throws Exception
	{
		AutoxSession session = AutoxSession.startInteractive(ContentStream.fromFile(APP_CONFIG),
				sessionArgs("./output/session-html-skeleton"));
		
		try
		{
			session.executeSteps(
					"<s:ui-goto-page uri=\"/html-skeleton.html\"/>"
					+ "<s:sleep time=\"2000\"/>");
			
			String skeleton = session.getPluginSession(PlaywrightPlugin.class)
					.execute(PlaywrightPluginSession::extractHtmlSkeleton);
			
			Assert.assertTrue(StringUtils.isNotBlank(skeleton), "Expected non-blank HTML skeleton");
			Assert.assertTrue(skeleton.contains("<body"), "Expected body root in skeleton: " + skeleton);
			Assert.assertTrue(skeleton.contains("id=\"mainContent\""), "Expected main content id: " + skeleton);
			Assert.assertTrue(skeleton.contains("data-testid=\"username-field\""), "Expected username test id: " + skeleton);
			Assert.assertTrue(skeleton.contains("id=\"loginBtn\""), "Expected login button: " + skeleton);
			Assert.assertTrue(skeleton.contains("Short help text"), "Expected short text node: " + skeleton);
			Assert.assertFalse(skeleton.contains("intentionally longer than fifty characters"),
					"Long text node should be omitted: " + skeleton);
			Assert.assertFalse(skeleton.contains("should-not-appear-in-skeleton"),
					"Script content should be omitted: " + skeleton);
			Assert.assertFalse(skeleton.contains("<script"), "Script tags should be omitted: " + skeleton);
			Assert.assertFalse(skeleton.contains("<style"), "Style tags should be omitted: " + skeleton);
			Assert.assertTrue(skeleton.contains("id=\"childFrame\""), "Expected iframe element: " + skeleton);
			Assert.assertTrue(skeleton.contains("id=\"frameInput\""), "Expected nested iframe content: " + skeleton);
			Assert.assertTrue(skeleton.contains("data-testid=\"frame-input\""), "Expected iframe input test id: " + skeleton);
			Assert.assertTrue(skeleton.contains("id=\"shadowBtn\"") || skeleton.contains("data-testid=\"shadow-button\""),
					"Expected open shadow DOM content: " + skeleton);
		}finally
		{
			session.close();
		}
	}
	
	/**
	 * Interactive APIs from child threads: navigate, HTML snapshot via handle, UI click, runFunction.
	 */
	@Test
	public void testCrossThreadUiSnapshotAndOperations() throws Exception
	{
		AutoxSession session = AutoxSession.startInteractive(ContentStream.fromFile(APP_CONFIG),
				sessionArgs("./output/session-cross-thread-ui"));
		
		try
		{
			runOnChild("goto-index", () ->
			{
				session.executeSteps("<s:ui-goto-page uri=\"/index.html\"/>");
			});
			
			AtomicReference<String> mhtmlRef = new AtomicReference<>();
			runOnChild("html-snapshot", () ->
			{
				IPluginSessionHandle<PlaywrightPluginSession> handle = session.getPluginSession(PlaywrightPlugin.class);
				String mhtml = handle.execute(PlaywrightPluginSession::captureHtmlSnapshot);
				Assert.assertTrue(StringUtils.isNotBlank(mhtml), "Expected non-blank MHTML snapshot");
				mhtmlRef.set(mhtml);
			});
			Assert.assertTrue(StringUtils.isNotBlank(mhtmlRef.get()));
			
			runOnChild("button-click", () ->
			{
				session.executeSteps(
						"<s:ui-click locator=\"id: button\"/>"
						+ "<s:sleep time=\"1000\"/>"
						+ "<s:ui-assert-value locator=\"xpath: //input[@name='statusFld']\" value=\"button Clicked\"/>");
			});
			
			runOnChild("snapshot-after-click", () ->
			{
				String mhtml = session.getPluginSession(PlaywrightPlugin.class)
						.execute(PlaywrightPluginSession::captureHtmlSnapshot);
				Assert.assertTrue(StringUtils.isNotBlank(mhtml));
			});
			
			runOnChild("run-function", () ->
			{
				session.executeSteps(
						"<function name=\"crossThreadFn\">"
						+ "<s:return value=\"string: from-child\"/>"
						+ "</function>");
				Assert.assertEquals(session.runFunction("crossThreadFn"), "from-child");
			});
		}finally
		{
			session.close();
		}
	}
	
	private static void runOnChild(String name, ChildWork work) throws Exception
	{
		CountDownLatch done = new CountDownLatch(1);
		AtomicReference<Throwable> error = new AtomicReference<>();
		
		Thread thread = new Thread(() ->
		{
			try
			{
				work.run();
			}catch(Throwable ex)
			{
				error.set(ex);
			}finally
			{
				done.countDown();
			}
		}, "t-autox-session-" + name);
		
		thread.start();
		Assert.assertTrue(done.await(120, TimeUnit.SECONDS), "Child thread timed out: " + name);
		
		if(error.get() != null)
		{
			if(error.get() instanceof Exception)
			{
				throw (Exception) error.get();
			}
			
			if(error.get() instanceof Error)
			{
				throw (Error) error.get();
			}
			
			throw new RuntimeException(error.get());
		}
	}
	
	@Test
	public void testInteractiveReportGeneratedOnClose() throws Exception
	{
		File reportFolder = new File("./output/session-report-links");
		
		try (AutoxSession session = AutoxSession.startInteractive(ContentStream.fromFile(APP_CONFIG),
				sessionArgs(reportFolder.getPath())))
		{
			Assert.assertNotNull(session.getAutomationContext().getReportFolder());
			
			session.loadXml(ContentStream.fromString(
					"<testData xmlns:s=\"http://autox.yukthitech.com/steps\">\n"
					+ "  <function name=\"reportFnA\">\n"
					+ "    <s:log message=\"report fn A\"/>\n"
					+ "  </function>\n"
					+ "  <function name=\"reportFnB\">\n"
					+ "    <s:log message=\"report fn B\"/>\n"
					+ "    <s:return value=\"string: b-ok\"/>\n"
					+ "  </function>\n"
					+ "</testData>",
					"host:session-report.xml"));
			
			Assert.assertNull(session.runFunction("reportFnA"));
			Assert.assertEquals(session.runFunction("reportFnB"), "b-ok");
			
			session.executeSteps("<s:log message=\"report executeSteps\"/>");
		}
		
		File indexHtml = new File(reportFolder, "index.html");
		Assert.assertTrue(indexHtml.isFile(), "index.html missing");
		Assert.assertTrue(new File(reportFolder, "test-results.json").isFile(), "test-results.json missing");
		Assert.assertTrue(new File(reportFolder, "logs").isDirectory(), "logs folder missing");
		
		String indexContent = FileUtils.readFileToString(indexHtml, Charset.defaultCharset());
		Assert.assertTrue(indexContent.contains("Interactive Run"), "interactive report should use Interactive Run wording");
		Assert.assertFalse(indexContent.contains("Test Suites"), "interactive report should not use Test Suites heading");
		Assert.assertFalse(indexContent.contains("Test Cases"), "interactive report should not use Test Cases heading");
		Assert.assertFalse(indexContent.contains("Test Suite Name"), "interactive report should not include suite filters");
		Assert.assertTrue(indexContent.contains("js/interactive-index.js"), "interactive report should load interactive-index.js");
		
		String resultsJson = FileUtils.readFileToString(new File(reportFolder, "test-results.json"), Charset.defaultCharset());
		Assert.assertTrue(resultsJson.contains("\"executionType\" : \"interactive\"")
				|| resultsJson.contains("\"executionType\":\"interactive\""),
				"test-results.json should mark executionType as interactive");
		
		// Names must stay URL-safe so index.html System Log links resolve (no spaces / '#')
		Assert.assertTrue(new File(reportFolder, "logs/tc_interactive-run_reportFnA-1.js").isFile(),
				"expected tc_interactive-run_reportFnA-1.js");
		Assert.assertTrue(new File(reportFolder, "logs/tc_interactive-run_reportFnB-2.js").isFile(),
				"expected tc_interactive-run_reportFnB-2.js");
		Assert.assertTrue(new File(reportFolder, "logs/tc_interactive-run_executeSteps-3.js").isFile(),
				"expected tc_interactive-run_executeSteps-3.js");
	}
	
	@Test
	public void testInteractiveWithoutReportFolderUsesLog4jOnly() throws Exception
	{
		try (AutoxSession session = AutoxSession.startInteractive(ContentStream.fromFile(APP_CONFIG),
				sessionArgsWithoutReportFolder()))
		{
			Assert.assertNull(session.getAutomationContext().getReportFolder());
			
			session.loadXml(ContentStream.fromString(
					"<testData xmlns:s=\"http://autox.yukthitech.com/steps\">\n"
					+ "  <function name=\"noReportFn\">\n"
					+ "    <s:log message=\"no report folder\"/>\n"
					+ "  </function>\n"
					+ "</testData>",
					"host:session-no-report.xml"));
			
			Assert.assertNull(session.runFunction("noReportFn"));
		}
		
		Assert.assertNull(AutomationContext.getInstance());
	}
	
	@Test
	public void testExecuteReadsAttributeAndRenamesWorker() throws Exception
	{
		String workerName = "autox-session-execute-test";
		
		try (AutoxSession session = AutoxSession.startInteractive(ContentStream.fromFile(APP_CONFIG),
				sessionArgs("./output/session-execute-attr")))
		{
			session.execute(ctx ->
			{
				Thread.currentThread().setName(workerName);
				return null;
			});
			
			session.loadXml(ContentStream.fromString(
					"<testData xmlns:s=\"http://autox.yukthitech.com/steps\">\n"
					+ "  <function name=\"sessionExecuteSum\">\n"
					+ "    <s:set expression=\"sumResult\" value=\"expr: param.a + param.b | int: $\"/>\n"
					+ "  </function>\n"
					+ "</testData>",
					"host:session-execute-attr.xml"));
			
			Map<String, Object> params = new HashMap<>();
			params.put("a", 11);
			params.put("b", 31);
			Assert.assertNull(session.runFunction("sessionExecuteSum", params));
			
			Object sum = session.execute(ctx -> ctx.getAttribute("sumResult"));
			Assert.assertEquals(sum, 42);
			
			String nameAfterRun = session.execute(ctx -> Thread.currentThread().getName());
			Assert.assertEquals(nameAfterRun, workerName);
		}
	}
	
	@FunctionalInterface
	private interface ChildWork
	{
		void run() throws Exception;
	}
}
