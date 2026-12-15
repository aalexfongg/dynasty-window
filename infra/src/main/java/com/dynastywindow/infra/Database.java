package com.dynastywindow.infra;

import software.amazon.awscdk.Duration;
import software.amazon.awscdk.RemovalPolicy;
import software.amazon.awscdk.services.ec2.InstanceClass;
import software.amazon.awscdk.services.ec2.InstanceSize;
import software.amazon.awscdk.services.ec2.InstanceType;
import software.amazon.awscdk.services.rds.Credentials;
import software.amazon.awscdk.services.rds.DatabaseInstance;
import software.amazon.awscdk.services.rds.DatabaseInstanceEngine;
import software.amazon.awscdk.services.rds.PostgresEngineVersion;
import software.amazon.awscdk.services.rds.PostgresInstanceEngineProps;
import software.amazon.awscdk.services.rds.StorageType;
import software.amazon.awscdk.services.secretsmanager.ISecret;
import software.constructs.Construct;

/**
 * RDS PostgreSQL on the smallest Graviton instance, single-AZ, in the isolated data subnets.
 *
 * <p>RDS generates the master password into Secrets Manager; the API and the Lambda read it from there with their
 * IAM roles, so no credential appears in code, CloudFormation or task definitions. The database only holds caches
 * that are refetched from Sleeper and FantasyCalc, which is why one day of backups and single-AZ are enough.
 */
public class Database extends Construct {

    public static final String NAME = "dynasty";

    private final DatabaseInstance instance;

    public Database(Construct scope, String id, Network network, boolean deletionProtection) {
        super(scope, id);
        instance = DatabaseInstance.Builder.create(this, "Postgres")
                .engine(DatabaseInstanceEngine.postgres(PostgresInstanceEngineProps.builder()
                        .version(PostgresEngineVersion.VER_17).build()))
                .instanceType(InstanceType.of(InstanceClass.BURSTABLE4_GRAVITON, InstanceSize.MICRO))
                .vpc(network.vpc())
                .vpcSubnets(network.dataSubnets())
                .credentials(Credentials.fromGeneratedSecret("dynasty_admin"))
                .databaseName(NAME)
                .allocatedStorage(20)
                .maxAllocatedStorage(20)
                .storageType(StorageType.GP3)
                .storageEncrypted(true)
                .multiAz(false)
                .publiclyAccessible(false)
                .backupRetention(Duration.days(1))
                .deletionProtection(deletionProtection)
                .removalPolicy(RemovalPolicy.SNAPSHOT)
                .enablePerformanceInsights(false)
                .autoMinorVersionUpgrade(true)
                .build();
    }

    public DatabaseInstance instance() {
        return instance;
    }

    public ISecret secret() {
        return instance.getSecret();
    }

    /** JDBC URL for the API. RDS for PostgreSQL 15+ requires TLS by default. */
    public String jdbcUrl() {
        return "jdbc:postgresql://" + instance.getDbInstanceEndpointAddress() + ":"
                + instance.getDbInstanceEndpointPort() + "/" + NAME + "?sslmode=require";
    }
}
