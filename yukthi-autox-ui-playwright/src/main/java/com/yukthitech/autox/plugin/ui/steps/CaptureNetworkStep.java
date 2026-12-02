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

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import org.apache.commons.io.FileUtils;

import com.yukthitech.autox.Executable;
import com.yukthitech.autox.Group;
import com.yukthitech.autox.IStep;
import com.yukthitech.autox.IStepContainer;
import com.yukthitech.autox.Param;
import com.yukthitech.autox.SourceType;
import com.yukthitech.autox.common.SkipParsing;
import com.yukthitech.autox.context.AutomationContext;
import com.yukthitech.autox.context.ReportLogFile;
import com.yukthitech.autox.exec.report.IExecutionLogger;
import com.yukthitech.autox.exec.report.LogLevel;
import com.yukthitech.autox.plugin.ui.NetworkCapture;
import com.yukthitech.autox.plugin.ui.PlaywrightPlugin;
import com.yukthitech.autox.plugin.ui.PlaywrightPluginSession;

/**
 * Captures xhr/fetch network calls for all child steps and adds a zip (per-call JSON + body files) to the log.
 * 
 * @author akiran
 */
@Executable(name = "uiCaptureNetwork", group = Group.Ui, requiredPluginTypes = PlaywrightPlugin.class,
		message = "Captures xhr/fetch network calls for all the steps under current step into a zip of JSON + body files")
public class CaptureNetworkStep extends AbstractUiStep implements IStepContainer
{
	private static final long serialVersionUID = 1L;

	/**
	 * Group of steps/validations to be executed as part of this step.
	 */
	@SkipParsing
	@Param(description = "Group of steps/validations to be executed while network capture is active.")
	private List<IStep> steps = new ArrayList<IStep>();

	/**
	 * Name of the network capture zip file to be created.
	 */
	@Param(name = "file-name", description = "Name of the network capture zip file to be created. .zip extension is appended if needed.",
			sourceType = SourceType.EXPRESSION)
	private Object fileName;

	/* (non-Javadoc)
	 * @see com.yukthitech.autox.IStepContainer#addStep(com.yukthitech.autox.IStep)
	 */
	@Override
	public void addStep(IStep step)
	{
		steps.add(step);
	}

	@Override
	public List<IStep> getSteps()
	{
		return steps;
	}

	public void setFileName(Object fileName)
	{
		this.fileName = fileName;
	}

	@Override
	public void execute(AutomationContext context, IExecutionLogger exeLogger) throws Exception
	{
		String nameStr = String.valueOf(fileName);
		exeLogger.debug("Network capture started with file-name: {}", nameStr);

		ReportLogFile reportZip = exeLogger.createFile(nameStr, ".zip");
		PlaywrightPluginSession session = AutomationContext.getInstance().getExecutionContextManager()
				.getPluginSession(PlaywrightPlugin.class);
		NetworkCapture networkCapture = session.ui(driverName).startNetworkCapture();

		try
		{
			AutomationContext.getInstance().getStepsExecutor().execute(steps, null, null);
		}finally
		{
			File tempZip = null;

			try
			{
				tempZip = networkCapture.finish();
				FileUtils.copyFile(tempZip, reportZip.getFile());

				exeLogger.logFile("Network capture is generated", LogLevel.INFO, reportZip);
			}catch(Exception ex)
			{
				exeLogger.warn("Network capture could not be finalized. Error: {}", "" + ex);
			}finally
			{
				if(tempZip != null)
				{
					tempZip.delete();
				}
			}
		}
	}

	/* (non-Javadoc)
	 * @see java.lang.Object#toString()
	 */
	@Override
	public String toString()
	{
		StringBuilder builder = new StringBuilder();
		builder.append("Capture Network [");
		builder.append("File-name: ").append(fileName);
		builder.append("]");
		return builder.toString();
	}
}
