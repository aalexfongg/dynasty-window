rootProject.name = "dynasty-window-refresh"

// The refresh job reuses the API's providers, stores and Flyway migrations, so the Lambda and the API
// always agree on the schema and on how Sleeper and FantasyCalc responses are parsed.
includeBuild("../api")
