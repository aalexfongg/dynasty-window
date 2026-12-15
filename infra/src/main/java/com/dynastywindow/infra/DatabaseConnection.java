package com.dynastywindow.infra;

import software.amazon.awscdk.services.iam.IGrantable;
import software.amazon.awscdk.services.ssm.IStringParameter;
import software.amazon.awscdk.services.ssm.SecureStringParameterAttributes;
import software.amazon.awscdk.services.ssm.StringParameter;
import software.constructs.Construct;

/**
 * The Postgres connection string, kept in SSM Parameter Store as a SecureString (standard tier: free).
 *
 * <p>The parameter is created once by hand ({@code aws ssm put-parameter --type SecureString ...}), because
 * CloudFormation can't create SecureStrings, and it means the password never passes through CDK, CloudFormation or
 * GitHub. Functions get the parameter's name in an environment variable and read it with their IAM role at startup.
 * Pointing the app at another database (RDS, Aurora, another Neon branch) means changing this one value.
 */
public class DatabaseConnection extends Construct {

    public static final String ENV_VARIABLE = "DB_URL_PARAMETER";

    private final IStringParameter parameter;

    public DatabaseConnection(Construct scope, String id, String parameterName) {
        super(scope, id);
        parameter = StringParameter.fromSecureStringParameterAttributes(this, "Url",
                SecureStringParameterAttributes.builder().parameterName(parameterName).build());
    }

    public String parameterName() {
        return parameter.getParameterName();
    }

    /** Allows reading (and decrypting, with the account's default aws/ssm key) the connection string. */
    public void grantRead(IGrantable grantee) {
        parameter.grantRead(grantee);
    }
}
