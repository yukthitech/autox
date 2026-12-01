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
package com.yukthitech.autox;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;

import com.yukthitech.utils.cli.CliArgument;

/**
 * Command line mapper bean to accept basic extended arguments.
 * @author akiran
 */
public class AutoxCliArguments
{
	/**
	 * Test suites folders from where test suites has to be loaded. This overrides folder specified in app config file.
	 */
	@CliArgument(name = "tsf", longName = "test-suite-folders", description = "Test suites folders (comma separated) from where test suites has to be loaded. This overrides folders specified in app config file.", required = false)
	private String testSuiteFolders;
	
	/**
	 * If specified the execution will be limited only for this test suites and test-cases of this execution suite.
	 */
	@CliArgument(name = "es", longName = "execution-suite", description = "Execution suite to be executed", required = false)
	private String executionSuite;

	/**
	 * If specified the execution will be limited only for this test suites.
	 */
	@CliArgument(name = "ts", longName = "test-suites", description = "Test suites to be executed (comma separated)", required = false)
	private String testSuites;
	
	/**
	 * If specified, test cases only with specified names will be executed. Users has to ensure dependency test cases, if any, are also included.
	 */
	@CliArgument(name = "tc", longName = "test-cases", description = "Test cases to be executed (comma separated). All dependency test cases also should be included.", required = false)
	private String testCases;
	
	/**
	 * If specified, function only with specified name will be executed.
	 */
	@CliArgument(name = "fn", longName = "function", description = "Function to be executed. If specified, testcases, test-suites and other execute options will be ignored.", required = false)
	private String function;

	/**
	 * Used to specify application properties which can then be injected into config files using {{}} expressions.
	 */
	@CliArgument(name = "prop", longName = "property-file", description = "Used to specify application properties which can then be injected into config files using #{} expressions", required = false)
	private String propertiesFile;

	/**
	 * Folder in which reports should be generated.
	 */
	@CliArgument(name = "rf", longName = "reports-folder", description = "Folder in which reports should be generated. Required for CLI suite/function runs; optional for interactive AutoxSession (omit for Log4j-only logging).", required = false)
	private String reportsFolder;
	
	/**
	 * Flag to indicate report opening.
	 */
	@CliArgument(name = "rod", longName = "report-opening-disabled", description = "Boolean value to disable report opening at end. Which is not desired in CI/CD.", required = false)
	private boolean reportOpeningDisalbed;

	/**
	 * If specified, debugging will get enabled on specified port.
	 */
	@CliArgument(name = "dport", longName = "debug-port", description = "If specified, debugging will get enabled on specified port", required = false)
	private int debugPort;
	
	/**
	 * Comma separated folder paths to which execution should be limited.
	 */
	@CliArgument(name = "flmt", longName = "folder-limits", description = "Comma separated folder paths to which execution should be limited.", required = false)
	private String folderLimits;

	/**
	 * Comma-separated automation event listener class names ({@code IAutomationListener}).
	 * Combined with {@code -Dautox.eventListeners}; duplicate types are ignored.
	 */
	@CliArgument(name = "el", longName = "event-listeners", description = "Comma-separated automation event listener class names (IAutomationListener). Combined with -Dautox.eventListeners; duplicate types ignored.", required = false)
	private String eventListeners;

	/**
	 * Sets the if specified the execution will be limited only for this test
	 * suites and test-cases of this execution suite.
	 *
	 * @param executionSuite the new if specified the execution will be limited
	 *        only for this test suites and test-cases of this execution suite
	 */
	public void setExecutionSuite(String executionSuite)
	{
		this.executionSuite = executionSuite;
	}
	
	/**
	 * Gets the if specified the execution will be limited only for this test
	 * suites and test-cases of this execution suite.
	 *
	 * @return the if specified the execution will be limited only for this test
	 *         suites and test-cases of this execution suite
	 */
	public String getExecutionSuite()
	{
		return executionSuite;
	}

	/**
	 * Gets the test suites folder from where test suites has to be loaded. This
	 * overrides folder specified in app config file.
	 *
	 * @return the test suites folder from where test suites has to be loaded
	 */
	public String getTestSuiteFolders()
	{
		return testSuiteFolders;
	}

	/**
	 * Sets the test suites folder from where test suites has to be loaded. This
	 * overrides folder specified in app config file.
	 *
	 * @param testSuiteFolder
	 *            the new test suites folder from where test suites has to be
	 *            loaded
	 */
	public void setTestSuiteFolders(String testSuiteFolder)
	{
		this.testSuiteFolders = testSuiteFolder;
	}

	/**
	 * Gets the if specified the execution will be limited only for this test suites.
	 *
	 * @return the if specified the execution will be limited only for this test suites
	 */
	public String getTestSuites()
	{
		return testSuites;
	}

	/**
	 * Sets the if specified the execution will be limited only for this test suites.
	 *
	 * @param testSuites the new if specified the execution will be limited only for this test suites
	 */
	public void setTestSuites(String testSuites)
	{
		this.testSuites = testSuites;
	}
	
	/**
	 * Fetches test suite names in the form of set.
	 * @return test suites to be executed, if specified. Otherwise null.
	 */
	public Set<String> getTestSuitesSet()
	{
		if(StringUtils.isBlank(testSuites))
		{
			return null;
		}
		
		Set<String> suites = new HashSet<>( Arrays.asList(testSuites.trim().split("\\s*\\,\\s*")) );
		return suites;
	}

	/**
	 * Gets the if specified, test cases only with specified names will be executed. Users has to ensure dependency test cases, if any, are also included.
	 *
	 * @return the if specified, test cases only with specified names will be executed
	 */
	public String getTestCases()
	{
		return testCases;
	}

	/**
	 * Sets the if specified, test cases only with specified names will be executed. Users has to ensure dependency test cases, if any, are also included.
	 *
	 * @param testCases the new if specified, test cases only with specified names will be executed
	 */
	public void setTestCases(String testCases)
	{
		this.testCases = testCases;
	}
	
	/**
	 * Fetches test case names in the form of set.
	 * @return test cases to be executed, if specified. Otherwise null.
	 */
	public Set<String> getTestCasesSet()
	{
		if(StringUtils.isBlank(testCases))
		{
			return null;
		}
		
		Set<String> cases = new HashSet<>( Arrays.asList(testCases.trim().split("\\s*\\,\\s*")) );
		return cases;
	}

	/**
	 * Gets the used to specify application properties which can then be injected into config files using {{}} expressions.
	 *
	 * @return the used to specify application properties which can then be injected into config files using {{}} expressions
	 */
	public String getPropertiesFile()
	{
		return propertiesFile;
	}

	/**
	 * Sets the used to specify application properties which can then be injected into config files using {{}} expressions.
	 *
	 * @param properties the new used to specify application properties which can then be injected into config files using {{}} expressions
	 */
	public void setPropertiesFile(String properties)
	{
		this.propertiesFile = properties;
	}

	/**
	 * Gets the folder in which reports should be generated.
	 *
	 * @return the folder in which reports should be generated
	 */
	public String getReportsFolder()
	{
		return reportsFolder;
	}

	/**
	 * Sets the folder in which reports should be generated.
	 *
	 * @param reportsFolder the new folder in which reports should be generated
	 */
	public void setReportsFolder(String reportsFolder)
	{
		this.reportsFolder = reportsFolder;
	}

	/**
	 * Gets the flag to indicate report opening.
	 *
	 * @return the flag to indicate report opening
	 */
	public boolean isReportOpeningDisalbed()
	{
		return reportOpeningDisalbed;
	}

	/**
	 * Sets the flag to indicate report opening.
	 *
	 * @param reportOpeningDisalbed the new flag to indicate report opening
	 */
	public void setReportOpeningDisalbed(boolean reportOpeningDisalbed)
	{
		this.reportOpeningDisalbed = reportOpeningDisalbed;
	}

	/**
	 * Gets the if specified, debugging will get enabled on specified port.
	 *
	 * @return the if specified, debugging will get enabled on specified port
	 */
	public int getDebugPort()
	{
		return debugPort;
	}

	/**
	 * Sets the if specified, debugging will get enabled on specified port.
	 *
	 * @param debugPort the new if specified, debugging will get enabled on
	 *        specified port
	 */
	public void setDebugPort(int debugPort)
	{
		this.debugPort = debugPort;
	}

	/**
	 * Gets the comma separated folder paths to which execution should be limited.
	 *
	 * @return the comma separated folder paths to which execution should be limited
	 */
	public String getFolderLimits()
	{
		return folderLimits;
	}

	/**
	 * Sets the comma separated folder paths to which execution should be limited.
	 *
	 * @param folderLimits the new comma separated folder paths to which execution should be limited
	 */
	public void setFolderLimits(String folderLimits)
	{
		this.folderLimits = folderLimits;
	}

	/**
	 * Gets comma-separated automation event listener class names from CLI.
	 */
	public String getEventListeners()
	{
		return eventListeners;
	}

	/**
	 * Sets comma-separated automation event listener class names from CLI.
	 */
	public void setEventListeners(String eventListeners)
	{
		this.eventListeners = eventListeners;
	}
	
	/**
	 * Gets the if specified, function only with specified name will be
	 * executed.
	 *
	 * @return the if specified, function only with specified name will be
	 *         executed
	 */
	public String getFunction()
	{
		return function;
	}

	/**
	 * Sets the if specified, function only with specified name will be
	 * executed.
	 *
	 * @param function the new if specified, function only with specified name
	 *        will be executed
	 */
	public void setFunction(String function)
	{
		this.function = function;
	}

	/**
	 * Fetches the folder limits as file objects.
	 * @return folder limits as files
	 */
	public List<File> getFolderLimitFiles()
	{
		if(StringUtils.isBlank(folderLimits))
		{
			return null;
		}
		
		String files[] = folderLimits.split("\\s*\\,\\s*");
		List<File> resList = new ArrayList<>();
		
		for(String path : files)
		{
			File file = new File(path);
			
			if(!file.exists() || !file.isDirectory())
			{
				System.err.println("Invalid limit folder specified: " + path);
				System.exit(-1);
			}
			
			resList.add(file);
		}
		
		return resList;
	}
}
