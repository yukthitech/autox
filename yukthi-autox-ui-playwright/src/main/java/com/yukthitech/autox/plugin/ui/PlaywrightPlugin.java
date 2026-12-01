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
package com.yukthitech.autox.plugin.ui;

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.yukthitech.autox.Executable;
import com.yukthitech.autox.Group;
import com.yukthitech.autox.Param;
import com.yukthitech.autox.plugin.AbstractPlugin;
import com.yukthitech.autox.plugin.PluginEvent;
import com.yukthitech.ccg.xml.util.ValidateException;
import com.yukthitech.ccg.xml.util.Validateable;
import com.yukthitech.utils.exceptions.InvalidArgumentException;
import com.yukthitech.utils.exceptions.InvalidStateException;

/**
 * Plugin needed by playwright based steps or validators.
 * @author akiran
 */
@Executable(name = "PlaywrightPlugin", group = Group.NONE, message = "Plugin needed by playwright/ui-automation based steps or validators.")
@PluginEvent(
		name = IUiEvent.EVENT_INIT, 
		description = "Invoked when creating new session. Opening base url performing authentication can be done here")
public class PlaywrightPlugin extends AbstractPlugin<PlaywrightPluginArgs, PlaywrightPluginSession> implements Validateable
{
	private static Logger logger = LogManager.getLogger(PlaywrightPlugin.class);
	
	/**
	 * Playwright drivers to use for automation.
	 */
	@Param(description = "Name to basic configuration to be used for different drivers. Like - name, browser-type, headless, etc.", required = true)
	private Map<String, PlaywrightDriverConfig> drivers = new LinkedHashMap<>();
	
	/**
	 * Active driver name, useful during driver reset.
	 */
	private String defaultDriverName;
	
	/**
	 * Base url of the application.
	 */
	@Param(description = "Base url to be used for ui automation", required = true)
	private String baseUrl;
	
	/**
	 * Timeout in millis used for playwright actions like click, fill, etc. This is intentionally smaller than
	 * playwright default (30 sec), as the callers (steps) have their own retry mechanism.
	 */
	@Param(description = "Timeout in millis used for playwright actions like click, fill, etc. Must be greater than zero. Default: 1000", required = false, defaultValue = "1000")
	private double actionTimeoutMillis = 1000;
	
	/* (non-Javadoc)
	 * @see com.yukthitech.autox.config.IPlugin#getArgumentBeanType()
	 */
	@Override
	public Class<PlaywrightPluginArgs> getArgumentBeanType()
	{
		return PlaywrightPluginArgs.class;
	}

	/**
	 * Adds specified driver configuration.
	 * @param driverConfig configuration to be added
	 */
	public void addDriver(PlaywrightDriverConfig driverConfig) throws ValidateException
	{
		driverConfig.validate();
		
		drivers.put(driverConfig.getName(), driverConfig);
	}
	
	/**
	 * Fetches the first default driver name. If no default driver
	 * is specified, first driver will be used as default one. 
	 * @return Default driver name
	 */
	private String findDefaultDriverName()
	{
		String firstName = null;
		
		for(String name : drivers.keySet())
		{
			firstName = firstName == null ? name : firstName;
			
			if(drivers.get(name).isDefault())
			{
				return name;
			}
		}
		
		return firstName;
	}
	
	public PlaywrightDriverConfig getDriverConfig(String name)
	{
		PlaywrightDriverConfig driverConfig = drivers.get(name);

		if(driverConfig == null)
		{
			throw new InvalidArgumentException("No driver-config found with name: " + name);
		}
		
		return driverConfig;
	}
	
	/**
	 * Sets the base url of the application.
	 *
	 * @param baseUrl the new base url of the application
	 */
	public void setBaseUrl(String baseUrl)
	{
		if(baseUrl.endsWith("/"))
		{
			baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
		}
		
		this.baseUrl = baseUrl;
	}
	
	/**
	 * Gets the base url of the application.
	 *
	 * @return the base url of the application
	 */
	String getBaseUrl()
	{
		return baseUrl;
	}
	
	String getDefaultDriverName()
	{
		return defaultDriverName;
	}
	
	/**
	 * Sets the timeout in millis used for playwright actions.
	 *
	 * @param actionTimeoutMillis timeout in millis, should be greater than zero
	 */
	public void setActionTimeoutMillis(double actionTimeoutMillis)
	{
		if(actionTimeoutMillis <= 0)
		{
			throw new InvalidArgumentException("actionTimeoutMillis must be greater than zero: {}", actionTimeoutMillis);
		}
		
		this.actionTimeoutMillis = actionTimeoutMillis;
	}
	
	/**
	 * Gets the timeout in millis used for playwright actions.
	 *
	 * @return action timeout in millis
	 */
	public double getActionTimeoutMillis()
	{
		return actionTimeoutMillis;
	}
	
	/* (non-Javadoc)
	 * @see com.yukthitech.automation.config.IConfiguration#initialize(com.yukthitech.automation.AutomationContext, java.lang.Object)
	 */
	@Override
	public void initialize(PlaywrightPluginArgs args)
	{
		String driverName = args.getWebDriver();
		
		if(driverName == null)
		{
			driverName = findDefaultDriverName();
			
			logger.debug("As no web driver is specified in command line arguments, using default driver - " + driverName);
		}
		else
		{
			logger.debug("Using driver specified in command line argument - " + driverName);
		}
		
		PlaywrightDriverConfig driverConfig = drivers.get(driverName);
		
		if(driverConfig == null)
		{
			throw new InvalidStateException("No web driver is defined with name - {}", driverName);
		}
		
		defaultDriverName = driverName;
		
		//sessions are not cached (each session owns isolated workspaces on pooled shared browsers), 
		// so super.initialize() (which creates session cache) is intentionally not called
		
		// launch the active driver's browser pool so first UI use is not a cold start
		warmup();
	}

	/**
	 * Warms the browser pool for the active/default driver (from {@link #initialize} or the
	 * configured default). Does not open a workspace/context. Idempotent.
	 */
	public void warmup()
	{
		String driverName = defaultDriverName;

		if(StringUtils.isBlank(driverName))
		{
			driverName = findDefaultDriverName();
		}

		if(StringUtils.isBlank(driverName))
		{
			throw new InvalidStateException("No driver is configured to warm up");
		}

		warmup(driverName);
	}

	/**
	 * Warms the browser pool for the named driver. Does not open a workspace/context. Idempotent.
	 *
	 * @param driverName configured driver name
	 */
	public void warmup(String driverName)
	{
		PlaywrightDriverConfig driverConfig = getDriverConfig(driverName);
		logger.info("Warming Playwright browser pool for driver: {}", driverName);
		PlaywrightManager.getInstance().warmup(driverConfig);
	}
	
	@Override
	protected PlaywrightPluginSession createSession()
	{
		return new PlaywrightPluginSession(this, defaultDriverName);
	}
	
	@Override
	public PlaywrightPluginSession newSession()
	{
		return createSession();
	}
	
	@Override
	public void releaseSession(PlaywrightPluginSession session)
	{
		session.close();
	}
	
	@Override
	public void close()
	{
		//sessions are not cached, and shared browsers are owned by PlaywrightManager
	}
	
	/* (non-Javadoc)
	 * @see com.yukthitech.ccg.xml.util.Validateable#validate()
	 */
	@Override
	public void validate() throws ValidateException
	{
		if(drivers.isEmpty())
		{
			throw new ValidateException("No drivers are specified.");
		}
		
		if(StringUtils.isBlank(baseUrl))
		{
			throw new ValidateException("No base url is specified.");
		}
		
		if(actionTimeoutMillis <= 0)
		{
			throw new ValidateException("actionTimeoutMillis must be greater than zero: " + actionTimeoutMillis);
		}
	}
}
