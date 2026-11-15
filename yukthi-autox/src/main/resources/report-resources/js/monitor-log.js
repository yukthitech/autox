document.addEventListener("DOMContentLoaded", function()
{
	var VueApi = window.Vue;

	function escapeHtml(text)
	{
		return String(text)
			.replace(/&/g, "&amp;")
			.replace(/</g, "&lt;")
			.replace(/>/g, "&gt;")
			.replace(/"/g, "&quot;")
			.replace(/'/g, "&#39;");
	}

	VueApi.createApp({
		data: function()
		{
			return {
				searchByMessage: "",
				messages: []
			};
		},
		computed: {
			filteredMessages: function()
			{
				var self = this;

				return this.messages.filter(function(item)
				{
					if(!self.searchByMessage || self.searchByMessage.length <= 0)
					{
						return true;
					}

					var searchByMessage = self.searchByMessage.toLowerCase().trim();
					var filters = searchByMessage.split(/\s*\|\s*/);

					for(var i = 0; i < filters.length; i++)
					{
						if(filters[i].length <= 0)
						{
							continue;
						}

						if(item.line.toLowerCase().indexOf(filters[i]) >= 0)
						{
							return true;
						}
					}

					return false;
				});
			}
		},
		mounted: function()
		{
			this.initContent();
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
			initContent: function()
			{
				var container = document.getElementById("logContentContainer");
				var content = container ? container.textContent.trim() : "";
				var contentArr = content.split("\n");
				var messages = [];

				for(var i = 0; i < contentArr.length; i++)
				{
					var line = contentArr[i];

					// Skip blank lines but keep leading indentation (stack frames).
					if(!line || /^\s*$/.test(line))
					{
						continue;
					}

					var escaped = escapeHtml(line);
					escaped = escaped.replace(/\t/g, "&nbsp;&nbsp;&nbsp;&nbsp;");
					escaped = escaped.replace(/ /g, "&nbsp;");

					messages.push({
						lineNo: (i + 1),
						line: escaped
					});
				}

				this.messages = messages;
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
			goToLine: function(line)
			{
				this.searchByMessage = "";

				var location = window.location.href;

				if(location.indexOf("#") > 0)
				{
					location = location.substr(0, location.indexOf("#"));
				}

				var self = this;
				this.$nextTick(function()
				{
					window.location.href = location + "#line_" + line;
					var el = document.getElementById("line_" + line);

					if(el)
					{
						el.scrollIntoView({ block: "center" });
					}
				});
			}
		}
	}).mount("#app");
});
