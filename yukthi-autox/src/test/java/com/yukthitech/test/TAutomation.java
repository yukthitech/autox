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
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.commons.collections.CollectionUtils;
import org.testng.Assert;
import org.testng.annotations.Test;

import com.yukthitech.autox.AutomationLauncher;
import com.yukthitech.autox.common.IAutomationConstants;
import com.yukthitech.autox.exec.report.FinalReport;
import com.yukthitech.autox.exec.report.FinalReport.TestSuiteResult;
import com.yukthitech.autox.test.TestStatus;
import com.yukthitech.test.beans.ExecutionResult;

public class TAutomation extends BaseTestCases
{
	private void assertListenerFired()
	{
		TestAutomationListener listener = TestAutomationListener.getLastInstance();
		Assert.assertNotNull(listener, "Expected TestAutomationListener to have been registered");
		Assert.assertNotNull(listener.getStartTime());
		Assert.assertNotNull(listener.getEndTime());
		Assert.assertTrue(CollectionUtils.isNotEmpty(listener.getMessages()));
		listener.print();
	}
	
	private void testSuccessCases(String reportFolder) throws Exception
	{
		AutomationLauncher.systemExitEnabled = false;
		
		AutomationLauncher.main(new String[] {"./src/test/resources/app-configuration.xml", 
				"-rf", reportFolder, 
				"-prop", "./src/test/resources/app.properties", 
				//"-ts", "ui-test-suites"
				//"-tc", "mongoQueryWithObj"
				//"-list", "com.yukthitech.autox.event.DemoModeAutomationListener"
			});
		
		ExecutionResult exeResult = objectMapper.readValue(new File(reportFolder, "test-results.json"), ExecutionResult.class);
		Assert.assertEquals(exeResult.getTestCaseErroredCount(), 0, "Found one more test cases errored.");
		Assert.assertEquals(exeResult.getTestCaseFailureCount(), 0, "Found one more test cases failed.");
		Assert.assertEquals(exeResult.getTestCaseSkippedCount(), 0, "Found one more test cases skipped.");
		
		assertListenerFired();
	}
	
	@Test
	public void testSuccessCases() throws Exception
	{
		System.setProperty(IAutomationConstants.AUTOX_SYS_PROP_LISTENERS, TestAutomationListener.class.getName());
		
		try
		{
			testSuccessCases("./output/success");
		}finally
		{
			System.clearProperty(IAutomationConstants.AUTOX_SYS_PROP_LISTENERS);
		}
	}

	/**
	 * Runs the DB-free UI parallel suite against an isolated report folder.
	 * Does not assert on the static TestAutomationListener (unsafe under concurrent sessions).
	 */
	private void testParallelUiCases(String reportFolder) throws Exception
	{
		AutomationLauncher.systemExitEnabled = false;
		
		AutomationLauncher.main(new String[] {"./src/test/resources/app-configuration-ui-parallel.xml",
				"-tsf", "./src/test/resources/new-test-suites/ui-parallel",
				"-rf", reportFolder,
				"-prop", "./src/test/resources/app.properties",
				"-ts", "ui-parallel-test-suites",
				"--report-opening-disabled", "true"
			});
		
		ExecutionResult exeResult = objectMapper.readValue(new File(reportFolder, "test-results.json"), ExecutionResult.class);
		Assert.assertEquals(exeResult.getTestCaseErroredCount(), 0, "Found one more test cases errored.");
		Assert.assertEquals(exeResult.getTestCaseFailureCount(), 0, "Found one more test cases failed.");
		Assert.assertEquals(exeResult.getTestCaseSkippedCount(), 0, "Found one more test cases skipped.");
	}

	@Test
	public void testParallelExecution() throws Exception
	{
		AutomationLauncher.systemExitEnabled = false;
		
		CountDownLatch latch = new CountDownLatch(2);
		AtomicReference<Throwable> error1 = new AtomicReference<>();
		AtomicReference<Throwable> error2 = new AtomicReference<>();
		
		new Thread(() -> 
		{
			try
			{
				testParallelUiCases("./output/parallel/1");
			}catch(Throwable ex)
			{
				error1.set(ex);
				ex.printStackTrace();
			}finally
			{
				latch.countDown();
			}
		}, "Parallel 1").start();
		
		new Thread(() -> 
		{
			try
			{
				testParallelUiCases("./output/parallel/2");
			}catch(Throwable ex)
			{
				error2.set(ex);
				ex.printStackTrace();
			}finally
			{
				latch.countDown();
			}
		}, "Parallel 2").start();
		
		latch.await();
		
		Assert.assertNull(error1.get(), "Parallel 1 failed: " + error1.get());
		Assert.assertNull(error2.get(), "Parallel 2 failed: " + error2.get());
	}
	
	@Test
	public void testExecutionSuite() throws Exception
	{
		System.setProperty(IAutomationConstants.AUTOX_SYS_PROP_LISTENERS, TestAutomationListener.class.getName());
		
		try
		{
			AutomationLauncher.main(new String[] {"./src/test/resources/app-configuration.xml", 
					"-rf", "./output/exeSuite", 
					"-prop", "./src/test/resources/app.properties", 
					"-es", "executionSuite1"
				});
			
			FinalReport report = objectMapper.readValue(new File("./output/exeSuite/test-results.json"), FinalReport.class);
			
			// Test suite with dependency test case
			TestSuiteResult tsResult = report.getTestSuiteResult("attr-test-suites");
			Assert.assertEquals(tsResult.getTestCaseResults().size(), 2, "Found invalid number of test cases in: attr-test-suites");
			
			// Combination of test cases across entries
			tsResult = report.getTestSuiteResult("jobj-test-suites");
			Assert.assertEquals(tsResult.getTestCaseResults().size(), 3, "Found invalid number of test cases in: jobj-test-suites");

			// Simple execution of specified test cases
			tsResult = report.getTestSuiteResult("lang-test-suites");
			Assert.assertEquals(tsResult.getTestCaseResults().size(), 2, "Found invalid number of test cases in: lang-test-suites");

			// Test suite execution with empty test case entries
			tsResult = report.getTestSuiteResult("assert-test-suites");
			Assert.assertTrue(tsResult.getTestCaseResults().size() > 1, "Found invalid number of test cases in: assert-test-suites");

			Assert.assertEquals(report.getTestCaseErroredCount(), 0, "Found one more test cases errored.");
			Assert.assertEquals(report.getTestCaseFailureCount(), 0, "Found one more test cases failed.");
			Assert.assertEquals(report.getTestCaseSkippedCount(), 0, "Found one more test cases skipped.");
			
			assertListenerFired();
		}finally
		{
			System.setProperty(IAutomationConstants.AUTOX_SYS_PROP_LISTENERS, "");
		}
	}

	@Test
	public void testTsuiteAsExecutionSuite() throws Exception
	{
		System.setProperty(IAutomationConstants.AUTOX_SYS_PROP_LISTENERS, TestAutomationListener.class.getName());
		
		try
		{
			AutomationLauncher.main(new String[] {"./src/test/resources/app-configuration.xml", 
					"-rf", "./output/exeSuite-ts", 
					"-prop", "./src/test/resources/app.properties", 
					"-es", "lang-test-suites"
				});
			
			FinalReport report = objectMapper.readValue(new File("./output/exeSuite-ts/test-results.json"), FinalReport.class);
			
			Assert.assertEquals(report.getTestSuiteCount(), 1, "Found invalid number of test suites.");
			
			Assert.assertEquals(report.getTestCaseErroredCount(), 0, "Found one more test cases errored.");
			Assert.assertEquals(report.getTestCaseFailureCount(), 0, "Found one more test cases failed.");
			Assert.assertEquals(report.getTestCaseSkippedCount(), 0, "Found one more test cases skipped.");
			
			assertListenerFired();
		}finally
		{
			System.setProperty(IAutomationConstants.AUTOX_SYS_PROP_LISTENERS, "");
		}
	}

	@Test
	public void testGroupWiseExecution() throws Exception
	{
		System.setProperty("autox.executable.groups", "group1,group2");
		
		AutomationLauncher.main(new String[] {"./src/test/resources/app-configuration.xml", 
				"-rf", "./output/groups", 
				"-prop", "./src/test/resources/app.properties",
				//"-ts", "ui-test-suites"
				//"-tc", "fillForm"
				//"-list", "com.yukthitech.autox.event.DemoModeAutomationListener"
			});
		
		FinalReport exeResult = objectMapper.readValue(new File("./output/groups/test-results.json"), FinalReport.class);
		
		Assert.assertEquals(exeResult.getTestSuiteCount(), 2, "Found extra test suites.");
		Assert.assertEquals(exeResult.getTestCaseCount(), 4, "Found extra test cases.");
		
		Assert.assertEquals(exeResult.getTestSuiteSuccessCount(), 2, "Found invalid number of success test suites.");
	}

	/*
	@Test
	public void testMailPlugin() throws Exception
	{
		AutomationLauncher.main(new String[] {"./src/test/resources/app-configuration.xml",
				"-tsf", "./src/test/resources/new-test-suites/mail-test-suites",
				"-rf", "./output/mail", 
				"-prop", "./src/test/resources/app.properties", 
				//"--report-opening-disabled", "true",
				//"-ts", "rest-test-suites"
				//"-tc", "testGroupRecursion"
				//"-list", "com.yukthitech.autox.event.DemoModeAutomationListener"
			});
		
		FinalReport exeResult = objectMapper.readValue(new File("./output/mail/test-results.json"), FinalReport.class);
		
		Assert.assertEquals(exeResult.getTestSuiteCount(), 1, "Found one more test suites.");
		Assert.assertEquals(exeResult.getTestCaseCount(), 1, "Found one more test cases.");
		Assert.assertEquals(exeResult.getTestCaseCount(), 1, "Found one more test cases.");
	}
	*/

	@Test
	public void testGlobalSetupError() throws Exception
	{
		AutomationLauncher.main(new String[] {"./src/test/resources/app-configuration.xml",
				"-tsf", "./src/test/resources/new-test-suites/global-setup-err",
				"-rf", "./output/globalSetupErr", 
				"-prop", "./src/test/resources/app.properties", 
				"--report-opening-disabled", "true",
				//"-ts", "rest-test-suites"
				//"-tc", "testGroupRecursion"
				//"-list", "com.yukthitech.autox.event.DemoModeAutomationListener"
			});
		
		FinalReport exeResult = objectMapper.readValue(new File("./output/globalSetupErr/test-results.json"), FinalReport.class);
		
		Assert.assertEquals(exeResult.getTestSuiteCount(), 0, "Found one more test suites.");
		Assert.assertEquals(exeResult.getTestCaseCount(), 0, "Found one more test cases.");
		
		TestUtils.validateLogFile(new File("./output/globalSetupErr/logs/_global-setup.js"), 
				"_globalSetup",
				Arrays.asList("&lt;Test-Suite-Group&gt;(common.xml:4)"), 
				null, null);
	}

	@Test
	public void testGlobalCleanupError() throws Exception
	{
		AutomationLauncher.main(new String[] {"./src/test/resources/app-configuration.xml",
				"-tsf", "./src/test/resources/new-test-suites/global-cleanup-err",
				"-rf", "./output/globalCleanupErr", 
				"-prop", "./src/test/resources/app.properties", 
				"--report-opening-disabled", "true",
				//"-ts", "rest-test-suites"
				//"-tc", "testGroupRecursion"
				//"-list", "com.yukthitech.autox.event.DemoModeAutomationListener"
			});
		
		FinalReport exeResult = objectMapper.readValue(new File("./output/globalCleanupErr/test-results.json"), FinalReport.class);
		
		Assert.assertEquals(exeResult.getTestSuiteCount(), 1, "Found one more test suites.");
		Assert.assertEquals(exeResult.getTestCaseCount(), 1, "Found one more test cases.");
		
		TestUtils.validateLogFile(new File("./output/globalCleanupErr/logs/_global-setup.js"), 
				"_globalSetup",
				null,
				Arrays.asList("Message from global setup"), null);

		TestUtils.validateTestCase("test", exeResult, TestStatus.SUCCESSFUL, 
				null, 
				Arrays.asList("Message from testcase"), null, "globalCleanupErr");

		TestUtils.validateLogFile(new File("./output/globalCleanupErr/logs/_global-cleanup.js"), 
				"_globalCleanup",
				Arrays.asList("&lt;Test-Suite-Group&gt;(common.xml:8)"),
				null, null);
	}
}
