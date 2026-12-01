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
package com.yukthitech.autox.context;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.yukthitech.autox.exec.IExecutor;
import com.yukthitech.autox.plugin.IPlugin;
import com.yukthitech.autox.plugin.IPluginSession;
import com.yukthitech.utils.exceptions.InvalidStateException;

/**
 * Manages execution scopes across different executions/threads.
 * @author akranthikiran
 */
public class ExecutionContextManager
{
	private static Logger logger = LogManager.getLogger(ExecutionContextManager.class);
	
	private Map<Thread, ExecutionThreadStack> executionThreadLocal = new IdentityHashMap<>();
	
	private Map<IExecutor, ExecutionContext> executorContexts = new IdentityHashMap<>();
	
	/**
	 * Context which is created first (which would be test-suite-group based in general).
	 */
	private ExecutionContext globalContext;
	
	public ExecutionContextManager()
	{}
	
	/**
	 * Clears thread and executor context maps for this manager instance.
	 */
	public synchronized void reset()
	{
		executionThreadLocal.clear();
		executorContexts.clear();
		globalContext = null;
	}
	
	/**
	 * Executes specified supplier in the context of specified executor.
	 * @param <T>
	 * @param executor
	 * @param suppier
	 * @return
	 */
	public <T> T executeInContext(IExecutor executor, Supplier<T> suppier)
	{
		Thread currentThread = Thread.currentThread();
		String actName = currentThread.getName();
		
		setExecutor(executor);
		currentThread.setName(executor.getUniqueId());
		
		try
		{
			return suppier.get();
		}catch(RuntimeException ex) 
		{
			logger.error("An error occurred during context based execution: " + ex);
			throw ex;
		} finally
		{
			currentThread.setName(actName);
			clearExecutor(executor);
		}
	}
	
	public void executeInContext(IExecutor executor, Runnable suppier)
	{
		Supplier<Object> adapter = new Supplier<Object>()
		{
			@Override
			public Object get()
			{
				suppier.run();
				return null;
			}
		};

		executeInContext(executor, adapter);
	}

	synchronized ExecutionContext getContext(IExecutor executor)
	{
		ExecutionContext context = this.executorContexts.get(executor);
		
		if(context != null)
		{
			return context;
		}
		
		context = new ExecutionContext(this, executor);
		this.executorContexts.put(executor, context);
		
		return context;
	}
	
	/**
	 * Binds a long-lived executor on the current thread (interactive session).
	 * Caller must {@link #unbindLiveExecutor} on the same thread before reset/close.
	 */
	public synchronized void bindLiveExecutor(IExecutor executor)
	{
		setExecutor(executor);
	}
	
	/**
	 * Clears a previously {@link #bindLiveExecutor bound} executor and releases plugin sessions.
	 */
	public synchronized void unbindLiveExecutor(IExecutor executor)
	{
		clearExecutor(executor);
	}
	
	private synchronized void setExecutor(IExecutor executor)
	{
		ExecutionThreadStack executionContextStack = executionThreadLocal.get(Thread.currentThread());
		ExecutionContext context = getContext(executor);
		
		if(executionContextStack == null)
		{
			executionContextStack = new ExecutionThreadStack(context);
			executionThreadLocal.put(Thread.currentThread(), executionContextStack);
		}
		else
		{
			if(executionContextStack.getExecutionContext() != null)
			{
				throw new InvalidStateException("New executor being set without clearing old one. [Executor on stack: {}, Executor being set: {}]", 
						executionContextStack.getExecutionContext().executor, executor);
			}
			
			executionContextStack.setExecutionContext(context);
		}
		
		if(globalContext == null)
		{
			globalContext = context;
		}
		
		executionContextStack.executionStack.push(executor.getExecutable());
	}

	private synchronized void clearExecutor(IExecutor executor)
	{
		ExecutionThreadStack executionContextStack = executionThreadLocal.get(Thread.currentThread());
		
		if(executionContextStack == null || executionContextStack.getExecutionContext().executor != executor)
		{
			throw new InvalidStateException("Executor being cleared is not same executor found on stack. [Executor on stack: {}, Executor being poped: {}]", 
					executionContextStack.getExecutionContext().executor, executor);
		}
		
		executionContextStack.executionStack.pop(executor.getExecutable());
		executionContextStack.clearExecutionContext();
	}
	
	public ExecutionContext getExecutionContext()
	{
		return getExecutionContextStack().getExecutionContext();
	}
	
	public synchronized ExecutionThreadStack getExecutionContextStack()
	{
		ExecutionThreadStack executionContextStack = executionThreadLocal.get(Thread.currentThread());
		
		if(executionContextStack == null || executionContextStack.getExecutionContext() == null)
		{
			throw new NonExecutionThreadException("Execution context method is invoked by non-executor thread");
		}

		return executionContextStack;
	}
	
	public <P, S extends IPluginSession> S getPluginSession(Class<? extends IPlugin<?, S>> pluginType)
	{
		return getExecutionContextStack().getPluginSession(pluginType);
	}
	
	public ExecutionStack getExecutionStack()
	{
		return getExecutionContextStack().executionStack;
	}
	
	public synchronized void setGlobalAttribute(String name, Object value)
	{
		if(globalContext == null)
		{
			throw new InvalidStateException("No global context is created yet");
		}
		
		globalContext.setAttribute(name, value);
		
		executorContexts.values().forEach(context -> 
		{
			if(context == globalContext)
			{
				return;
			}
			
			context.setAttribute(name, value);
		});
	}
	
	public synchronized Object getGlobalAttribute(String name)
	{
		if(globalContext == null)
		{
			throw new InvalidStateException("No global context is created yet");
		}
		
		return globalContext.getAttribute(name);
	}
	
	public synchronized void close()
	{
		this.executionThreadLocal.clear();
	}
}
