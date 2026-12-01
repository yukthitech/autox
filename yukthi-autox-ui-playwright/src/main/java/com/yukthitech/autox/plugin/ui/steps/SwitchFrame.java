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

import org.apache.commons.lang3.StringUtils;

import com.yukthitech.autox.Executable;
import com.yukthitech.autox.Group;
import com.yukthitech.autox.Param;
import com.yukthitech.autox.context.AutomationContext;
import com.yukthitech.autox.exec.report.IExecutionLogger;
import com.yukthitech.autox.plugin.ui.PlaywrightPlugin;
import com.yukthitech.autox.plugin.ui.PlaywrightPluginSession;
import com.yukthitech.autox.plugin.ui.UiWorkspace;
import com.yukthitech.autox.plugin.ui.common.UiAutomationUtils;
import com.yukthitech.autox.plugin.ui.common.UiElement;
import com.yukthitech.ccg.xml.util.ValidateException;
import com.yukthitech.utils.exceptions.InvalidStateException;

/**
 * Helps in switching the frames.
 * 
 * @author akiran
 */
@Executable(name = "uiSwitchFrame", group = Group.Ui, requiredPluginTypes = PlaywrightPlugin.class, message = "Helps in switching the frames")
public class SwitchFrame extends AbstractUiStep
{
	private static final long serialVersionUID = 1L;

	/**
	 * Locator of the frame. Either locator or index is mandatory.
	 */
	@Param(description = "Locator (name/id or ui locator) of the frame. Either locator or index is mandatory.", required = false)
	private String locator;
	
	/**
	 * Index of the frame. Either locator or index is mandatory.
	 */
	@Param(description = "Index of the frame (among the child frames of current frame). Either locator or index is mandatory.", required = false)
	private Integer index;
	
	/**
	 * If true, switches back to the main frame of the page.
	 */
	@Param(description = "If true, switches back to the main frame (default content) of the page. Default: false", required = false)
	private boolean defaultContent = false;

	public void setLocator(String locator)
	{
		this.locator = locator;
	}

	public void setIndex(Integer index)
	{
		this.index = index;
	}
	
	public void setDefaultContent(boolean defaultContent)
	{
		this.defaultContent = defaultContent;
	}

	@Override
	public void execute(AutomationContext context, IExecutionLogger exeLogger)
	{
		PlaywrightPluginSession session = AutomationContext.getInstance().getExecutionContextManager().getPluginSession(PlaywrightPlugin.class);
		UiWorkspace workspace = session.ui(driverName);
		
		if(defaultContent)
		{
			exeLogger.trace("Switching to default content (main frame)");
			workspace.switchToMainFrame();
			return;
		}
		
		if(index != null)
		{
			exeLogger.trace("Switching to frame with index: {}", index);
			workspace.switchToFrame(index.intValue());
			return;
		}
		
		exeLogger.trace("Switching to frame with locator: {}", locator);
		
		if(!switchToFrame(workspace, exeLogger))
		{
			throw new InvalidStateException("No frame found with name/id/locator: {}", locator);
		}
	}
	
	/**
	 * Switches to frame by name, id or ui-locator (in that order).
	 * @return true if frame was found and switched to
	 */
	private boolean switchToFrame(UiWorkspace workspace, IExecutionLogger exeLogger)
	{
		//check by name or id
		if(workspace.switchToFrame(locator))
		{
			return true;
		}
		
		//check by ui locator
		try
		{
			UiElement element = UiAutomationUtils.findElement(driverName, (UiElement) null, locator);
			
			if(element != null)
			{
				return workspace.switchToFrame(element);
			}
		}catch(RuntimeException ex)
		{
			exeLogger.debug("Failed to find frame using locator '{}'. Error: {}", locator, "" + ex);
		}
		
		return false;
	}
	
	@Override
	public void validate() throws ValidateException
	{
		super.validate();
		
		if(!defaultContent && StringUtils.isBlank(locator) && index == null)
		{
			throw new ValidateException("Either of locator or index is mandatory (or defaultContent should be set to true).");
		}
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see java.lang.Object#toString()
	 */
	@Override
	public String toString()
	{
		StringBuilder builder = new StringBuilder();
		builder.append("Switch Frame [");

		builder.append("Locator: ").append(locator);
		builder.append(", Index: ").append(index);
		builder.append(", Default Content: ").append(defaultContent);

		builder.append("]");
		return builder.toString();
	}
}
