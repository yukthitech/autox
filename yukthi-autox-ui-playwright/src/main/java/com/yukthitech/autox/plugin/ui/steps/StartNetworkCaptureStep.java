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

import com.yukthitech.autox.Executable;
import com.yukthitech.autox.Group;
import com.yukthitech.autox.Param;
import com.yukthitech.autox.SourceType;
import com.yukthitech.autox.context.AutomationContext;
import com.yukthitech.autox.context.ReportLogFile;
import com.yukthitech.autox.exec.report.IExecutionLogger;
import com.yukthitech.autox.plugin.ui.NetworkCapture;
import com.yukthitech.autox.plugin.ui.PlaywrightPlugin;
import com.yukthitech.autox.plugin.ui.PlaywrightPluginSession;
import com.yukthitech.utils.exceptions.InvalidStateException;

/**
 * Starts xhr/fetch network capture. Pair with {@link EndNetworkCaptureStep} to finalize the zip log file.
 * 
 * @author akiran
 */
@Executable(name = "uiStartNetworkCapture", group = Group.Ui, requiredPluginTypes = PlaywrightPlugin.class,
		message = "Starts xhr/fetch network capture. Use ui-end-network-capture to finalize the zip of JSON + body files")
public class StartNetworkCaptureStep extends AbstractUiStep
{
	private static final long serialVersionUID = 1L;

	/**
	 * Name of the network capture zip file to be created.
	 */
	@Param(name = "file-name", description = "Name of the network capture zip file to be created. .zip extension is appended if needed.",
			sourceType = SourceType.EXPRESSION)
	private Object fileName;

	public void setFileName(Object fileName)
	{
		this.fileName = fileName;
	}

	@Override
	public void execute(AutomationContext context, IExecutionLogger exeLogger) throws Exception
	{
		if(context.getInternalAttribute(NetworkCaptureState.INTERNAL_ATTR_KEY) != null)
		{
			throw new InvalidStateException("Network capture is already active. Nested network capture is not supported.");
		}

		String nameStr = String.valueOf(fileName);
		exeLogger.debug("Network capture started with file-name: {}", nameStr);

		ReportLogFile reportZip = exeLogger.createFile(nameStr, ".zip");
		PlaywrightPluginSession session = context.getExecutionContextManager()
				.getPluginSession(PlaywrightPlugin.class);
		NetworkCapture networkCapture = session.ui(driverName).startNetworkCapture();

		context.setInternalAttribute(NetworkCaptureState.INTERNAL_ATTR_KEY,
				new NetworkCaptureState(networkCapture, reportZip));
	}

	/* (non-Javadoc)
	 * @see java.lang.Object#toString()
	 */
	@Override
	public String toString()
	{
		StringBuilder builder = new StringBuilder();
		builder.append("Start Network Capture [");
		builder.append("File-name: ").append(fileName);
		builder.append("]");
		return builder.toString();
	}
}
