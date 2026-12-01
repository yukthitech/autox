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
package com.yukthitech.autox.plugin.ui.steps;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.commons.lang3.StringUtils;

import com.yukthitech.autox.Executable;
import com.yukthitech.autox.Group;
import com.yukthitech.autox.Param;
import com.yukthitech.autox.SourceType;
import com.yukthitech.autox.common.IAutomationConstants;
import com.yukthitech.autox.context.AutomationContext;
import com.yukthitech.autox.exec.report.IExecutionLogger;
import com.yukthitech.autox.plugin.ui.PlaywrightPlugin;
import com.yukthitech.autox.plugin.ui.common.UiAutomationUtils;
import com.yukthitech.autox.test.TestCaseFailedException;
import com.yukthitech.utils.exceptions.InvalidStateException;

/**
 * Waits for locator to be part of the page and is visible.
 * @author akiran
 */
@Executable(name = "uiWaitFor", group = Group.Ui, requiredPluginTypes = PlaywrightPlugin.class, message = "Waits for (at least one) specified element to become visible/hidden")
public class WaitForStep extends AbstractParentUiStep
{
	private static final long serialVersionUID = 1L;

	/**
	 * locator to wait for.
	 */
	@Param(description = "Locator(s) of the element to be waited for", sourceType = SourceType.UI_LOCATOR)
	private List<String> locators;
	
	/**
	 * If true, this step waits for element with specified locator gets removed or hidden.
	 */
	@Param(description = "If true, this step waits for element with specified locator gets removed or hidden.\nDefault: false", required = false)
	private String hidden = "false";

	/**
	 * Context attribute that receives the first locator that satisfied the wait condition.
	 */
	@Param(description = "Optional. Name of the context attribute to set with the first locator that matched "
			+ "(became visible, or became hidden/absent when hidden=true). Useful when several candidate locators "
			+ "are waited for and later steps should use the one that appeared.", required = false, attrName = true)
	private String locatorAttr;
	
	/**
	 * Number of retries to happen. Default: 5
	 */
	@Param(description = "Number of retries to happen. Default: 5", required = false)
	private int retryCount = 60;
	
	/**
	 * Time gap between retries.
	 */
	@Param(description = "Time gap between retries. Default: 1000", required = false)
	private int retryTimeGapMillis = IAutomationConstants.ONE_SECOND;

	/**
	 * Sets the number of retries to happen. Default: 5.
	 *
	 * @param retryCount the new number of retries to happen
	 */
	public void setRetryCount(int retryCount)
	{
		this.retryCount = retryCount;
	}
	
	/**
	 * Sets the time gap between retries.
	 *
	 * @param retryTimeGapMillis the new time gap between retries
	 */
	public void setRetryTimeGapMillis(int retryTimeGapMillis)
	{
		this.retryTimeGapMillis = retryTimeGapMillis;
	}

	/**
	 * Sets the context attribute name that receives the matched locator.
	 *
	 * @param locatorAttr attribute name
	 */
	public void setLocatorAttr(String locatorAttr)
	{
		this.locatorAttr = locatorAttr;
	}

	/**
	 * Waits for the locators to become visible/hidden.
	 * @param context Current automation context 
	 */
	@Override
	public void execute(AutomationContext context, IExecutionLogger exeLogger)
	{
		boolean expectVisible = !"true".equals(hidden);
		exeLogger.debug("Waiting for element '{}' to become {}", locators, expectVisible ? "Visible" : "Invisible");

		AtomicReference<String> matchedLocator = new AtomicReference<>();
		
		try
		{
			UiAutomationUtils.validateWithWait(() -> 
			{
				for(String locator : this.locators)
				{
					if(UiAutomationUtils.isElementAvailable(driverName, parentElement, locator, expectVisible, exeLogger))
					{
						matchedLocator.set(locator);
						return true;
					}
				}
				
				return false;
			}, retryCount, retryTimeGapMillis, "Waiting for element: " + locators,
				new InvalidStateException("Failed to find element - " + locators));
			
		} catch(InvalidStateException ex)
		{
			throw new TestCaseFailedException(this, ex.getMessage(), ex);
		}

		if(StringUtils.isNotBlank(locatorAttr))
		{
			String locator = matchedLocator.get();
			exeLogger.debug("Setting matched locator '{}' on context attribute: {}", locator, locatorAttr);
			context.setAttribute(locatorAttr, locator);
		}
	}

	/**
	 * Gets the locator to wait for.
	 *
	 * @return the locator to wait for
	 */
	public List<String> getLocators()
	{
		return locators;
	}
	
	/**
	 * Sets the locator to wait for.
	 *
	 * @param locator the new locator to wait for
	 */
	public void addLocator(String locator)
	{
		if(this.locators == null)
		{
			this.locators = new ArrayList<>();
		}
		
		this.locators.add(locator);
	}
	
	/**
	 * Sets the if true, this step waits for element with specified locator gets removed or hidden.
	 *
	 * @param hidden the new if true, this step waits for element with specified locator gets removed or hidden
	 */
	public void setHidden(String hidden)
	{
		this.hidden = hidden;
	}
	
	/* (non-Javadoc)
	 * @see java.lang.Object#toString()
	 */
	@Override
	public String toString()
	{
		StringBuilder builder = new StringBuilder();
		builder.append("Waiting For [");

		builder.append("Locators: ").append(locators);
		builder.append(",").append("Hidden: ").append(hidden);
		builder.append(",").append("Locator Attr: ").append(locatorAttr);
		builder.append(",").append("Retry Count: ").append(retryCount);
		builder.append(",").append("Retry Gap: ").append(retryTimeGapMillis);

		builder.append("]");
		return builder.toString();
	}
}
