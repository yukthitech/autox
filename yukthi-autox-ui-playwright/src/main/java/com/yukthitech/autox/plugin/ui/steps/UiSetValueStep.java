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

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.yukthitech.autox.Executable;
import com.yukthitech.autox.Group;
import com.yukthitech.autox.Param;
import com.yukthitech.autox.SourceType;
import com.yukthitech.autox.context.AutomationContext;
import com.yukthitech.autox.exec.report.IExecutionLogger;
import com.yukthitech.autox.plugin.ui.PlaywrightPlugin;
import com.yukthitech.autox.plugin.ui.common.UiAutomationUtils;
import com.yukthitech.autox.plugin.ui.common.UiElement;
import com.yukthitech.autox.test.TestCaseFailedException;

/**
 * Populates specified field with specified value.
 * 
 * @author Pritam.
 */
@Executable(name = "uiSetValue", group = Group.Ui, requiredPluginTypes = PlaywrightPlugin.class, message = "Populates specified field with specified value")
public class UiSetValueStep extends AbstractParentUiStep
{
	private static final long serialVersionUID = 1L;

	/**
	 * The logger.
	 */
	private static Logger logger = LogManager.getLogger(UiSetValueStep.class);

	/**
	 * Locator of the element to be populated.
	 */
	@Param(description = "Locator of the element to be populated", sourceType = SourceType.UI_LOCATOR)
	private String locator;

	/**
	 * Value to be filled. 
	 */
	@Param(description = "Value to be filled with. Defaults to empty string.", required = false, sourceType = SourceType.EXPRESSION)
	private Object value;

	/**
	 * PressEnterAtEnd if true then for the provided action or else ignore.
	 */
	@Param(description = "If true, an enter-key press will be simulated on target element after populating value. Default: false", required = false)
	private boolean pressEnterAtEnd = false;

	/**
	 * If true, field is first cleared with empty value before setting the actual value.
	 */
	@Param(description = "If true, field is first set with empty value before setting the actual value. Default: false", required = false)
	private boolean preclear = false;

	/**
	 * Sets the html locator of the form or container (like DIV) enclosing the
	 * input elements.
	 *
	 * @param locator
	 *            the new html locator of the form or container (like DIV)
	 *            enclosing the input elements
	 */
	public void setLocator(String locator)
	{
		this.locator = locator;
	}

	/**
	 * Sets the value to be filled.
	 *
	 * @param value the new value to be filled
	 */
	public void setValue(Object value)
	{
		this.value = value;
	}

	/**
	 * Sets value for press enter at the end.
	 * 
	 * @param pressEnterAtEnd
	 *            the new press enter at the end.
	 */
	public void setPressEnterAtEnd(boolean pressEnterAtEnd)
	{
		this.pressEnterAtEnd = pressEnterAtEnd;
	}

	/**
	 * Sets whether the field should be cleared before setting the value.
	 *
	 * @param preclear the new preclear flag
	 */
	public void setPreclear(boolean preclear)
	{
		this.preclear = preclear;
	}
	
	public static boolean setUiValue(AutomationContext context, String driver, Object parentElement, String locator, Object value, boolean pressEnter)
	{
		return setUiValue(context, driver, parentElement, locator, value, pressEnter, false);
	}

	public static boolean setUiValue(AutomationContext context, String driver, Object parentElement, String locator, Object value, boolean pressEnter, boolean preclear)
	{
		if(value == null)
		{
			value = "";
		}

		if(preclear)
		{
			if(!UiAutomationUtils.populateField(driver, parentElement, locator, ""))
			{
				logger.error("Failed to pre-clear element '{}'", getLocatorWithParent(parentElement, locator));
				return false;
			}
		}
		
		if(!UiAutomationUtils.populateField(driver, parentElement, locator, value))
		{
			logger.error("Failed to fill element '{}' with value - {}", getLocatorWithParent(parentElement, locator), value);
			return false;
		}

		if(pressEnter)
		{
			logger.debug( "User has provided enter key to be pressed");
			UiElement element = UiAutomationUtils.findElement(driver, parentElement, locator);
			element.press("Enter");

			logger.debug("Successfully enter key is pressed");
		}
		
		return true;
	}

	/**
	 * Populates the target field with specified value.
	 * 
	 * @param context
	 *            Current automation context
	 */
	@Override
	public void execute(AutomationContext context, IExecutionLogger logger)
	{
		logger.debug("Populating field {} with value - {}", getLocatorWithParent(locator), value);
		
		if(!setUiValue(context, driverName, parentElement, locator, value, pressEnterAtEnd, preclear))
		{
			throw new TestCaseFailedException(this, "Failed to fill element '{}' with value - {}", getLocatorWithParent(locator), value);
		}
	}

	/* (non-Javadoc)
	 * @see java.lang.Object#toString()
	 */
	@Override
	public String toString()
	{
		StringBuilder builder = new StringBuilder();
		builder.append("Set Value [");

		builder.append("Locator: ").append(locator);
		builder.append(",").append("Value: ").append(value);

		builder.append("]");
		return builder.toString();
	}

}
