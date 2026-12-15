package com.dynastywindow.infra;

import java.util.ArrayList;
import java.util.List;
import software.amazon.awscdk.services.budgets.CfnBudget;
import software.constructs.Construct;

/**
 * A monthly AWS Budget for the whole account, emailing when actual spend passes 80% of the limit or the forecast
 * passes 100%. Budgets are free. This is the safety net for a pay-per-request design: if traffic ever spikes (a
 * shared link, a scraper), the alert arrives long before the bill matters.
 */
public class CostGuard extends Construct {

    public CostGuard(Construct scope, String id, int monthlyLimitUsd, String alertEmail) {
        super(scope, id);
        List<Object> notifications = new ArrayList<>();
        if (alertEmail != null && !alertEmail.isBlank()) {
            notifications.add(notification("ACTUAL", 80, alertEmail));
            notifications.add(notification("FORECASTED", 100, alertEmail));
        }
        CfnBudget.Builder.create(this, "MonthlyBudget")
                .budget(CfnBudget.BudgetDataProperty.builder()
                        .budgetName("dynasty-window-monthly")
                        .budgetType("COST")
                        .timeUnit("MONTHLY")
                        .budgetLimit(CfnBudget.SpendProperty.builder().amount(monthlyLimitUsd).unit("USD").build())
                        .build())
                .notificationsWithSubscribers(notifications)
                .build();
    }

    private static CfnBudget.NotificationWithSubscribersProperty notification(String type, int percent, String email) {
        return CfnBudget.NotificationWithSubscribersProperty.builder()
                .notification(CfnBudget.NotificationProperty.builder()
                        .notificationType(type)
                        .comparisonOperator("GREATER_THAN")
                        .threshold(percent)
                        .thresholdType("PERCENTAGE")
                        .build())
                .subscribers(List.of(CfnBudget.SubscriberProperty.builder()
                        .subscriptionType("EMAIL")
                        .address(email)
                        .build()))
                .build();
    }
}
