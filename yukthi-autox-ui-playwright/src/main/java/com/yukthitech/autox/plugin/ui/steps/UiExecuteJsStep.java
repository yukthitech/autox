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
import com.yukthitech.ccg.xml.util.ValidateException;
import com.yukthitech.utils.exceptions.InvalidArgumentException;

/**
 * Can be used to execute js code.
 * @author akiran
 */
@Executable(name = "uiExecuteJs", group = Group.Ui, requiredPluginTypes = PlaywrightPlugin.class, 
	message = "Can be used to execute js code in the browser (including in-page AJAX/fetch). If the result needs to be set on context, from js code 'return' should be used to return approp value. Returned Promises are awaited.")
public class UiExecuteJsStep extends AbstractUiStep
{
	private static final long serialVersionUID = 1L;

	/**
	 * Script to execute.
	 */
	@Param(description = "Script to execute")
	private String script;
	
	/**
	 * If specified, the result of the js execution (returned by 'return' statement) will be stored with this name on context. Default: null.
	 */
	@Param(description = "If specified, the result of the js execution (returned by 'return' statement) will be stored with this name on context. Default: null", required = false,
			attrName = true)
	private String resultAttribute;

	/**
	 * Sets the script to execute.
	 *
	 * @param script the new script to execute
	 */
	public void setScript(String script)
	{
		if(StringUtils.isBlank(script))
		{
			throw new InvalidArgumentException("Script can not be empty");
		}
		
		this.script = script;
	}
	
	/**
	 * Sets the if specified, the result of the js execution (returned by 'return' statement) will be stored with this name on context. Default: null.
	 *
	 * @param resultAttribute the new if specified, the result of the js execution (returned by 'return' statement) will be stored with this name on context
	 */
	public void setResultAttribute(String resultAttribute)
	{
		this.resultAttribute = resultAttribute;
	}
	
	/**
	 * Executes the script on current frame of the browser.
	 * @param context Current automation context 
	 */
	@Override
	public void execute(AutomationContext context, IExecutionLogger exeLogger)
	{
		exeLogger.trace("Executing JS script - {}", script);
		
		PlaywrightPluginSession session = AutomationContext.getInstance().getExecutionContextManager().getPluginSession(PlaywrightPlugin.class);
		
		//script is treated as body of a function (similar to selenium), so that 'return' can be used
		String functionScript = "() => {\n" + script + "\n}";
		Object res = session.ui(driverName).evaluate(functionScript);
		
		if(resultAttribute != null)
		{
			exeLogger.debug("Setting the result of JS execution as context attribute with name '{}'. Result: {}", resultAttribute, res);
			context.setAttribute(resultAttribute, res);
		}
	}
	
	@Override
	public void validate() throws ValidateException
	{
		super.validate();
		
		if(StringUtils.isBlank(script))
		{
			throw new ValidateException("Script cannot be empty.");
		}
	}

	/* (non-Javadoc)
	 * @see java.lang.Object#toString()
	 */
	@Override
	public String toString()
	{
		StringBuilder builder = new StringBuilder();
		builder.append("Execute Js Step [");

		builder.append("Script: ").append(script);

		builder.append("]");
		return builder.toString();
	}
}
