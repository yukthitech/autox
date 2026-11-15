document.addEventListener("DOMContentLoaded", function()
{
	var VueApi = window.Vue;

	VueApi.createApp({
		data: function()
		{
			return {
				status: "Test Case Status",
				searchTestSuiteName: "",
				searchTestCaseName: "",
				statusDropdownOpen: false,
				statusToName: {
					"Test Case Status": "ALL",
					"All": "ALL",
					"Success": "SUCCESSFUL",
					"Error": "ERRORED",
					"Failed": "FAILED",
					"Skipped": "SKIPPED"
				},
				testResults: {},
				testSuiteResults: []
			};
		},
		mounted: function()
		{
			this.fetchObjects();

			var self = this;
			document.addEventListener("click", function()
			{
				self.statusDropdownOpen = false;
			});
		},
		methods: {
			fetchObjects: function()
			{
				// reportData global variable present in included js file.
				this.testResults = reportData || {};
				this.testSuiteResults = this.testResults.testSuiteResults || [];

				for(var i = 0; i < this.testSuiteResults.length; i++)
				{
					var suiteResult = this.testSuiteResults[i];
					suiteResult.display = true;

					var testCaseResults = suiteResult.testCaseResults || [];

					for(var j = 0; j < testCaseResults.length; j++)
					{
						var testCaseObj = testCaseResults[j];
						testCaseObj.filterByStatus = false;
						testCaseObj.filterByTestCaseName = false;
						testCaseObj.display = true;
					}
				}
			},
			onChangeStatus: function(dataDisplay)
			{
				this.status = dataDisplay;
				this.statusDropdownOpen = false;
				this.applyFilter();
			},
			applyFilter: function()
			{
				var testCaseFilter = this.searchTestCaseName;
				testCaseFilter = (testCaseFilter && testCaseFilter.trim().length > 0) ? testCaseFilter.trim().toLowerCase() : null;

				var testSuiteFilter = this.searchTestSuiteName;
				testSuiteFilter = (testSuiteFilter && testSuiteFilter.trim().length > 0) ? testSuiteFilter.trim().toLowerCase() : null;

				var statusFilter = this.statusToName[this.status];
				statusFilter = (statusFilter != "ALL") ? statusFilter : null;

				for(var i = 0; i < this.testSuiteResults.length; i++)
				{
					var testSuiteObj = this.testSuiteResults[i];
					var testCaseResults = testSuiteObj.testCaseResults || [];

					testSuiteObj.display = false;

					if(testSuiteFilter && testSuiteObj.report.name.toLowerCase().indexOf(testSuiteFilter) < 0)
					{
						continue;
					}

					var filteredTcCount = 0;

					for(var j = 0; j < testCaseResults.length; j++)
					{
						var testCaseObj = testCaseResults[j];
						testCaseObj.display = false;

						if(statusFilter && testCaseObj.mainExecutionDetails.statusStr != statusFilter)
						{
							continue;
						}

						if(testCaseFilter && testCaseObj.name.toLowerCase().indexOf(testCaseFilter) < 0)
						{
							continue;
						}

						testCaseObj.display = true;
						filteredTcCount++;
					}

					if(filteredTcCount > 0)
					{
						testSuiteObj.display = true;
					}
				}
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
