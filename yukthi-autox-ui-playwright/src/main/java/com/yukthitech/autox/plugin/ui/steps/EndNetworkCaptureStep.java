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

import org.apache.commons.io.FileUtils;

import com.yukthitech.autox.AbstractStep;
import com.yukthitech.autox.Executable;
import com.yukthitech.autox.Group;
import com.yukthitech.autox.context.AutomationContext;
import com.yukthitech.autox.exec.report.IExecutionLogger;
import com.yukthitech.autox.exec.report.LogLevel;
import com.yukthitech.autox.plugin.ui.PlaywrightPlugin;
import com.yukthitech.utils.exceptions.InvalidStateException;

/**
 * Finalizes an active network capture started by {@link StartNetworkCaptureStep} and logs the zip file.
 * 
 * @author akiran
 */
@Executable(name = "uiEndNetworkCapture", group = Group.Ui, requiredPluginTypes = PlaywrightPlugin.class,
		message = "Finalizes xhr/fetch network capture started by ui-start-network-capture and logs the zip of JSON + body files")
public class EndNetworkCaptureStep extends AbstractStep
{
	private static final long serialVersionUID = 1L;

	@Override
	public void execute(AutomationContext context, IExecutionLogger exeLogger) throws Exception
	{
		NetworkCaptureState state = (NetworkCaptureState) context.getInternalAttribute(NetworkCaptureState.INTERNAL_ATTR_KEY);

		if(state == null)
		{
			throw new InvalidStateException("No active network capture found. Call ui-start-network-capture before ui-end-network-capture.");
		}

		exeLogger.debug("Finalizing network capture");

		File tempZip = null;

		try
		{
			try
			{
				tempZip = state.networkCapture.finish();
				FileUtils.copyFile(tempZip, state.reportZip.getFile());

				exeLogger.logFile("Network capture is generated", LogLevel.INFO, state.reportZip);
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
		}finally
		{
			context.setInternalAttribute(NetworkCaptureState.INTERNAL_ATTR_KEY, null);
		}
	}

	/* (non-Javadoc)
	 * @see java.lang.Object#toString()
	 */
	@Override
	public String toString()
	{
		return "End Network Capture";
	}
}
