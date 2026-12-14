# lambda

Daily cache refresh job, built in phase 6. On an EventBridge schedule it pulls
Sleeper's `/players/nfl` and FantasyCalc's dynasty values, writes them to RDS,
and records the result in the `data_refresh` table.
