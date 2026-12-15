package com.dynastywindow.infra;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import software.amazon.awscdk.Duration;
import software.amazon.awscdk.RemovalPolicy;
import software.amazon.awscdk.services.cloudwatch.Alarm;
import software.amazon.awscdk.services.cloudwatch.ComparisonOperator;
import software.amazon.awscdk.services.cloudwatch.MetricOptions;
import software.amazon.awscdk.services.cloudwatch.TreatMissingData;
import software.amazon.awscdk.services.cloudwatch.actions.SnsAction;
import software.amazon.awscdk.services.events.CronOptions;
import software.amazon.awscdk.services.events.Rule;
import software.amazon.awscdk.services.events.Schedule;
import software.amazon.awscdk.services.events.targets.LambdaFunction;
import software.amazon.awscdk.services.events.targets.LambdaFunctionProps;
import software.amazon.awscdk.services.lambda.Architecture;
import software.amazon.awscdk.services.lambda.Code;
import software.amazon.awscdk.services.lambda.Function;
import software.amazon.awscdk.services.lambda.Runtime;
import software.amazon.awscdk.services.logs.LogGroup;
import software.amazon.awscdk.services.logs.RetentionDays;
import software.amazon.awscdk.services.sns.Topic;
import software.amazon.awscdk.services.sns.subscriptions.EmailSubscription;
import software.constructs.Construct;

/**
 * The daily cache refresh: a Java 21 Lambda (see {@code lambda/}) on an EventBridge schedule that refreshes the
 * Sleeper player catalog and FantasyCalc values into RDS, plus an alarm when a run fails.
 *
 * <p>It runs at 10:00 UTC (5 or 6 AM US Eastern), after FantasyCalc's overnight update and before most people open
 * the app. EventBridge retries a failed run twice within two hours.
 */
public class RefreshJob extends Construct {

    public static final String SCHEDULE_HOUR_UTC = "10";

    private final Function function;
    private final Topic alarmTopic;

    public RefreshJob(Construct scope, String id, Network network, Database database, Path lambdaZip, String alertEmail) {
        super(scope, id);
        function = Function.Builder.create(this, "Function")
                .description("Daily refresh of the Sleeper player catalog and FantasyCalc values into RDS")
                .runtime(Runtime.JAVA_21)
                .architecture(Architecture.ARM_64)
                .handler("com.dynastywindow.refresh.RefreshHandler::handleRequest")
                .code(Code.fromAsset(lambdaZip.toString()))
                // Memory also buys CPU; parsing the ~5 MB player catalog is the heavy part.
                .memorySize(1024)
                .timeout(Duration.minutes(5))
                .vpc(network.vpc())
                .vpcSubnets(network.appSubnets())
                .environment(new TreeMap<>(Map.of(
                        "DB_SECRET_ARN", database.secret().getSecretArn(),
                        // A short job: skip the JIT's slower optimizing tier.
                        "JAVA_TOOL_OPTIONS", "-XX:+TieredCompilation -XX:TieredStopAtLevel=1")))
                .logGroup(LogGroup.Builder.create(this, "Logs")
                        .retention(RetentionDays.ONE_MONTH)
                        .removalPolicy(RemovalPolicy.DESTROY)
                        .build())
                // Retries come from the EventBridge target, so a failed run isn't retried twice over.
                .retryAttempts(0)
                .build();
        database.secret().grantRead(function);
        database.instance().getConnections().allowDefaultPortFrom(function, "Refresh Lambda");

        Rule.Builder.create(this, "DailySchedule")
                .description("Runs the cache refresh once a day")
                .schedule(Schedule.cron(CronOptions.builder().minute("0").hour(SCHEDULE_HOUR_UTC).build()))
                .targets(List.of(new LambdaFunction(function, LambdaFunctionProps.builder()
                        .retryAttempts(2)
                        .maxEventAge(Duration.hours(2))
                        .build())))
                .build();

        alarmTopic = Topic.Builder.create(this, "AlarmTopic").displayName("Dynasty Window refresh failures").build();
        if (alertEmail != null && !alertEmail.isBlank()) {
            alarmTopic.addSubscription(new EmailSubscription(alertEmail));
        }
        Alarm alarm = Alarm.Builder.create(this, "FailureAlarm")
                .alarmDescription("The daily refresh failed; the app is serving older cached values (shown in its footer).")
                .metric(function.metricErrors(MetricOptions.builder().period(Duration.hours(6)).build()))
                .threshold(1)
                .evaluationPeriods(1)
                .comparisonOperator(ComparisonOperator.GREATER_THAN_OR_EQUAL_TO_THRESHOLD)
                .treatMissingData(TreatMissingData.NOT_BREACHING)
                .build();
        alarm.addAlarmAction(new SnsAction(alarmTopic));
    }

    public Function function() {
        return function;
    }

    public Topic alarmTopic() {
        return alarmTopic;
    }
}
