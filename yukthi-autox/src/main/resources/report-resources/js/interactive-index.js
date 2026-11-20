document.addEventListener("DOMContentLoaded", function()
{
	var VueApi = window.Vue;

	VueApi.createApp({
		data: function()
		{
			return {
				testResults: {},
				invocations: []
			};
		},
		mounted: function()
		{
			this.fetchObjects();
		},
		methods: {
			fetchObjects: function()
			{
				// reportData global variable present in included js file.
				this.testResults = reportData || {};
				var suiteResults = this.testResults.testSuiteResults || [];
				var flat = [];

				for(var i = 0; i < suiteResults.length; i++)
				{
					var suiteResult = suiteResults[i];
					var suiteName = (suiteResult.report && suiteResult.report.name) ? suiteResult.report.name : "";
					var testCaseResults = suiteResult.testCaseResults || [];

					for(var j = 0; j < testCaseResults.length; j++)
					{
						var tcResult = testCaseResults[j];
						flat.push({
							name: tcResult.name,
							type: tcResult.type,
							suiteName: suiteName,
							mainExecutionDetails: tcResult.mainExecutionDetails,
							monitorLogs: tcResult.monitorLogs || {}
						});
					}
				}

				this.invocations = flat;
			},
			replaceAll: function(data, target, replacement)
			{
				return data.split(target).join(replacement);
			},
			replaceMessage: function(message)
			{
				if(!message)
				{
					return message;
				}

				return this.replaceAll(message, "/n", "<BR/>");
			}
		}
	}).mount("#app");
});
