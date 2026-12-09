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

import com.yukthitech.autox.context.ReportLogFile;
import com.yukthitech.autox.plugin.ui.NetworkCapture;

/**
 * Holds active network-capture state between start and end steps.
 * 
 * @author akiran
 */
class NetworkCaptureState
{
	/**
	 * Internal context attribute key for the active network capture.
	 */
	static final String INTERNAL_ATTR_KEY = "ui.networkCapture";

	final NetworkCapture networkCapture;

	final ReportLogFile reportZip;

	NetworkCaptureState(NetworkCapture networkCapture, ReportLogFile reportZip)
	{
		this.networkCapture = networkCapture;
		this.reportZip = reportZip;
	}
}
