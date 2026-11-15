document.addEventListener("DOMContentLoaded", function()
{
	var VueApi = window.Vue;

	VueApi.createApp({
		data: function()
		{
			return {
				filterLevel: "LEVEL",
				levels: ["ALL", "DEBUG", "SUMMARY", "WARN", "ERROR", "INFO", "TRACE"],
				levelDropdownOpen: false,
				searchByMessage: "",
				testLogs: {},
				messages: []
			};
		},
		computed: {
			filteredMessages: function()
			{
				var self = this;

				return this.messages.filter(function(item)
				{
					if(self.filterLevel != "ALL" && self.filterLevel != "LEVEL")
					{
						if(self.filterLevel != item.logLevel)
						{
							return false;
						}
					}

					if(self.searchByMessage && self.searchByMessage.length > 0)
					{
						var searchByMessage = self.searchByMessage.toLowerCase().trim();
						var filters = searchByMessage.split(/\s*\|\s*/);
						var matched = false;

						for(var i = 0; i < filters.length; i++)
						{
							if(filters[i].length <= 0)
							{
								continue;
							}

							if(item.message && item.message.toLowerCase().indexOf(filters[i]) >= 0)
							{
								matched = true;
								break;
							}
						}

						return matched;
					}

					return true;
				});
			}
		},
		mounted: function()
		{
			var self = this;

			document.addEventListener("click", function()
			{
				self.levelDropdownOpen = false;
			});

			this.fetchJsonObjects();
		},
		updated: function()
		{
			var self = this;
			this.$nextTick(function()
			{
				self.highlightCode();
			});
		},
		methods: {
			fetchJsonObjects: function()
			{
				var urlStr = window.location.search;
				urlStr = "./logs/" + urlStr.slice(1, urlStr.length) + ".js";
				this.importScript(urlStr, this.displayLogs.bind(this));
			},
			importScript: function(sSrc, fOnload)
			{
				var oScript = document.createElement("script");
				oScript.type = "text/javascript";

				if(fOnload)
				{
					oScript.onload = fOnload;
				}

				var logScript = document.getElementById("logScript");
				logScript.parentNode.insertBefore(oScript, logScript);
				oScript.src = sSrc;
			},
			displayLogs: function()
			{
				this.testLogs = {};
				this.messages = [];
				var lineNo = 1;

				for(var i = 0; i < logs.length; i++)
				{
					if(logs[i].type == "Header")
					{
						this.testLogs.name = logs[i].executorName;
						this.testLogs.description = logs[i].executorDescription;
						this.testLogs.startTimeStr = logs[i].startTimeStr;
						continue;
					}

					if(logs[i].type == "Footer")
					{
						this.testLogs.status = logs[i].status;
						this.testLogs.endTimeStr = logs[i].endTimeStr;
						this.testLogs.timeTaken = logs[i].timeTaken;
						continue;
					}

					logs[i].display = true;
					logs[i].lineNo = lineNo;
					this.messages.push(logs[i]);
					lineNo++;
				}
			},
			highlightCode: function()
			{
				if(typeof hljs === "undefined")
				{
					return;
				}

				var codeBlocks = document.querySelectorAll("#app code");

				for(var i = 0; i < codeBlocks.length; i++)
				{
					var block = codeBlocks[i];

					if(!block.parentElement || block.parentElement.tagName !== "PRE")
					{
						var pre = document.createElement("pre");
						pre.setAttribute("style", "padding: 4px; margin: 0.5em; display: inline-block;");
						block.parentNode.insertBefore(pre, block);
						pre.appendChild(block);
					}

					if(block.getAttribute("data-highlighted") === "yes")
					{
						continue;
					}

					hljs.highlightElement(block);
				}
			},
			onChangeLevel: function(data)
			{
				this.filterLevel = data;
				this.levelDropdownOpen = false;
			},
			replaceMessage: function(message)
			{
				if(!message)
				{
					return "";
				}

				var result = message.replace(/\n/g, "<BR/>");
				result = result.replace(/\t/g, "&nbsp;&nbsp;&nbsp;&nbsp;");
				return result;
			},
			getLogClass: function(level)
			{
				if(level == "ERROR")
				{
					return "errorVal";
				}

				if(level == "WARN")
				{
					return "warnVal";
				}

				if(level == "INFO")
				{
					return "infoVal";
				}

				return "defaultVal";
			},
			goToLine: function(line)
			{
				this.searchByMessage = "";
				this.filterLevel = "ALL";

				var location = window.location.href;

				if(location.indexOf("#") > 0)
				{
					location = location.substr(0, location.indexOf("#"));
				}

				var self = this;
				this.$nextTick(function()
				{
					window.location.href = location + "#line_" + line;
					self.scrollToLine(line);
				});
			},
			scrollToLine: function(line)
			{
				var el = document.getElementById("line_" + line);

				if(el)
				{
					el.scrollIntoView({ block: "center" });
				}
			}
		}
	}).mount("#app");
});
