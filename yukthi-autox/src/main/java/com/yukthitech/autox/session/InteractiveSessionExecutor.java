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

import java.util.concurrent.atomic.AtomicInteger;

import com.yukthitech.autox.context.AutomationContext;
import com.yukthitech.autox.exec.ExecutionType;
import com.yukthitech.autox.exec.Executor;
import com.yukthitech.autox.exec.report.ReportDataManager;
import com.yukthitech.autox.test.IEntryPoint;

/**
 * Long-lived executor bound for an interactive {@link AutoxSession}.
 * Plugin sessions stay checked out until the session closes.
 * When a report folder is configured, this is the report root with one suite
 * child so invocations appear as test cases in {@code FinalReport}.
 */
final class InteractiveSessionExecutor extends Executor implements IEntryPoint
{
	private static final InteractiveReportEntry SESSION_ENTRY = new InteractiveReportEntry(
			InteractiveReportEntry.CODE_SESSION, "interactive-session", "Interactive AutoxSession");
	
	private static final InteractiveReportEntry RUN_ENTRY = new InteractiveReportEntry(
			InteractiveReportEntry.CODE_SUITE, "interactive-run", "Interactive session run");
	
	private final AtomicInteger invocationCounter = new AtomicInteger();
	
	private final boolean reportingEnabled;
	
	private InteractiveInvocationExecutor runSuite;
	
	private boolean childFailed;
	
	InteractiveSessionExecutor(boolean reportingEnabled)
	{
		super(SESSION_ENTRY, null);
		this.reportingEnabled = reportingEnabled;
	}
	
	boolean isReportingEnabled()
	{
		return reportingEnabled;
	}
	
	void startReporting()
	{
		if(!reportingEnabled)
		{
			return;
		}
		
		ReportDataManager reportManager = reportManager();
		reportManager.executionStarted(ExecutionType.MAIN, this);
		
		runSuite = new InteractiveInvocationExecutor(RUN_ENTRY);
		addChildExector(runSuite);
		reportManager.executionStarted(ExecutionType.MAIN, runSuite);
		
		activeExecutionLogger = reportManager.getExecutionLogger(this);
	}
	
	void finishReporting()
	{
		if(!reportingEnabled)
		{
			return;
		}
		
		ReportDataManager reportManager = reportManager();
		
		if(runSuite != null)
		{
			if(childFailed)
			{
				reportManager.executionFailed(ExecutionType.MAIN, runSuite,
						"One or more interactive invocations failed");
			}
			else
			{
				reportManager.executionCompleted(ExecutionType.MAIN, runSuite);
			}
		}
		
		if(childFailed)
		{
			reportManager.executionFailed(ExecutionType.MAIN, this,
					"One or more interactive invocations failed");
		}
		else
		{
			reportManager.executionCompleted(ExecutionType.MAIN, this);
		}
		
		reportManager.generateReport();
		activeExecutionLogger = null;
	}
	
	/**
	 * Starts a report child for one invocation; returns null when reporting is disabled.
	 */
	InteractiveInvocationExecutor beginInvocation(Object executable)
	{
		if(!reportingEnabled)
		{
			return null;
		}
		
		InteractiveInvocationExecutor child = new InteractiveInvocationExecutor(executable);
		runSuite.attachChild(child);
		
		ReportDataManager reportManager = reportManager();
		reportManager.executionStarted(ExecutionType.MAIN, child);
		activeExecutionLogger = reportManager.getExecutionLogger(child);
		return child;
	}
	
	void endInvocation(InteractiveInvocationExecutor child, boolean success, String errorMessage)
	{
		if(!reportingEnabled || child == null)
		{
			return;
		}
		
		ReportDataManager reportManager = reportManager();
		
		if(success)
		{
			reportManager.executionCompleted(ExecutionType.MAIN, child);
		}
		else
		{
			childFailed = true;
			reportManager.executionErrored(ExecutionType.MAIN, child,
					errorMessage != null ? errorMessage : "Invocation failed");
		}
		
		// restore session-level logger between invocations
		activeExecutionLogger = reportManager.getExecutionLogger(this);
	}
	
	/**
	 * Builds a URL-safe invocation entry whose log file matches
	 * {@code tc_interactive-run_<name>.js} (same pattern as suite/test-case reports).
	 */
	InteractiveReportEntry nextInvocationEntry(String baseName, String description)
	{
		int n = invocationCounter.incrementAndGet();
		String safeBase = InteractiveReportEntry.toReportSafeName(baseName);
		String name = safeBase + "-" + n;
		String desc = description != null ? description : baseName;
		return new InteractiveReportEntry(InteractiveReportEntry.CODE_TESTCASE, name, desc);
	}
	
	@Override
	public String toText()
	{
		return getUniqueId();
	}
	
	private static ReportDataManager reportManager()
	{
		return (ReportDataManager) AutomationContext.getInstance().getReportDataManager();
	}
}
