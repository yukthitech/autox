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
package com.yukthitech.autox.debug.server.handler;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.yukthitech.autox.context.AutomationContext;
import com.yukthitech.autox.debug.common.ClientMssgDebuggerInit;
import com.yukthitech.autox.debug.common.ServerMssgConfirmation;

/**
 * Used to execute test case fully/partially in interactive environment.
 * @author akiran
 */
public class DebuggerInitHandler extends AbstractServerDataHandler<ClientMssgDebuggerInit>
{
	private static Logger logger = LogManager.getLogger(DebuggerInitHandler.class);

	/**
	 * {@link AutomationContext#getSessionData()} key for debugger client init completion.
	 */
	private static final String SESSION_KEY_DEBUGGER_INITIALIZED = "debuggerInitialized";

	public DebuggerInitHandler()
	{
		super(ClientMssgDebuggerInit.class);
	}
	
	/**
	 * Whether the current session's debug client has sent init (session-scoped).
	 */
	public static boolean isInitialized()
	{
		AutomationContext ctx = AutomationContext.getInstance();

		if(ctx == null)
		{
			return false;
		}

		return Boolean.TRUE.equals(ctx.getSessionData(SESSION_KEY_DEBUGGER_INITIALIZED));
	}

	@Override
	public void processData(ClientMssgDebuggerInit data)
	{
		logger.debug("Executing interactive test case command: {}", data);
		
		debugFlowManager.setDebugPoints(data.getDebugPoints());
		automationContext.setSessionData(SESSION_KEY_DEBUGGER_INITIALIZED, Boolean.TRUE);
		
		debugFlowManager.sendClientMessage(new ServerMssgConfirmation(data.getRequestId(), true, null));
	}
}
