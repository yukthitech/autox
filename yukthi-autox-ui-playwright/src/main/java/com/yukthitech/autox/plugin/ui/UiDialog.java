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

import java.util.function.Consumer;

import com.microsoft.playwright.Dialog;

/**
 * Wrapper over playwright dialog (alert / confirm / prompt / beforeunload) which tracks the handling status.
 * Accept / dismiss are always executed through the owning workspace, so that the playwright
 * calls happen on the browser thread.
 *
 * @author akiran
 */
public class UiDialog
{
	private final Dialog dialog;

	/**
	 * Executor which runs the specified runnable on the playwright browser thread.
	 */
	private final Consumer<Runnable> browserExecutor;

	private final String type;

	private final String message;

	private final String defaultValue;

	private boolean resolved;

	private boolean accepted;

	/**
	 * Expected to be invoked on the playwright browser thread (from dialog listener).
	 */
	UiDialog(Dialog dialog, Consumer<Runnable> browserExecutor)
	{
		this.dialog = dialog;
		this.browserExecutor = browserExecutor;
		this.type = dialog.type();
		this.message = dialog.message();
		this.defaultValue = dialog.defaultValue();
	}

	public String getType()
	{
		return type;
	}

	public String getMessage()
	{
		return message;
	}

	public String getDefaultValue()
	{
		return defaultValue;
	}

	public synchronized boolean isResolved()
	{
		return resolved;
	}

	/**
	 * Flag indicating if dialog was resolved by accepting it. Valid only if dialog is resolved.
	 */
	public synchronized boolean isAccepted()
	{
		return accepted;
	}

	public void accept()
	{
		accept(null);
	}

	/**
	 * Accepts the dialog.
	 * @param promptText text to be entered in prompt dialog. Can be null.
	 */
	public synchronized void accept(String promptText)
	{
		if(resolved)
		{
			return;
		}

		browserExecutor.accept(() ->
		{
			if(promptText != null)
			{
				dialog.accept(promptText);
			}
			else
			{
				dialog.accept();
			}
		});

		resolved = true;
		accepted = true;
	}

	public synchronized void dismiss()
	{
		if(resolved)
		{
			return;
		}

		browserExecutor.accept(() -> dialog.dismiss());

		resolved = true;
		accepted = false;
	}

	@Override
	public String toString()
	{
		return String.format("Dialog[type: %s, message: %s]", type, message);
	}
}
