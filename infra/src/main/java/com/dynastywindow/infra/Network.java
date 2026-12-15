package com.dynastywindow.infra;

import java.util.List;
import software.amazon.awscdk.services.ec2.AmazonLinux2023ImageSsmParameterProps;
import software.amazon.awscdk.services.ec2.AmazonLinuxCpuType;
import software.amazon.awscdk.services.ec2.InstanceClass;
import software.amazon.awscdk.services.ec2.InstanceSize;
import software.amazon.awscdk.services.ec2.InstanceType;
import software.amazon.awscdk.services.ec2.MachineImage;
import software.amazon.awscdk.services.ec2.NatInstanceProps;
import software.amazon.awscdk.services.ec2.NatInstanceProviderV2;
import software.amazon.awscdk.services.ec2.NatProvider;
import software.amazon.awscdk.services.ec2.NatTrafficDirection;
import software.amazon.awscdk.services.ec2.Peer;
import software.amazon.awscdk.services.ec2.Port;
import software.amazon.awscdk.services.ec2.SubnetConfiguration;
import software.amazon.awscdk.services.ec2.SubnetSelection;
import software.amazon.awscdk.services.ec2.SubnetType;
import software.amazon.awscdk.services.ec2.Vpc;
import software.constructs.Construct;

/**
 * A two-AZ VPC with three tiers: public (the NAT instance), app (API tasks and the refresh Lambda, with outbound
 * internet for Sleeper and FantasyCalc) and data (RDS, no internet route at all).
 *
 * <p>Outbound traffic goes through one t4g.nano NAT instance (about $3/month) instead of a managed NAT gateway
 * (about $33/month plus data charges). The trade-off is that the instance is a single point of failure for outbound
 * calls; the app already serves cached data when an upstream is unreachable, so a NAT outage degrades freshness,
 * not availability.
 */
public class Network extends Construct {

    private final Vpc vpc;

    public Network(Construct scope, String id) {
        super(scope, id);
        NatInstanceProviderV2 nat = NatProvider.instanceV2(NatInstanceProps.builder()
                .instanceType(InstanceType.of(InstanceClass.T4G, InstanceSize.NANO))
                .machineImage(MachineImage.latestAmazonLinux2023(AmazonLinux2023ImageSsmParameterProps.builder()
                        .cpuType(AmazonLinuxCpuType.ARM_64).build()))
                .defaultAllowedTraffic(NatTrafficDirection.OUTBOUND_ONLY)
                .build());
        vpc = Vpc.Builder.create(this, "Vpc")
                .maxAzs(2)
                .natGateways(1)
                .natGatewayProvider(nat)
                .subnetConfiguration(List.of(
                        SubnetConfiguration.builder().name("public").subnetType(SubnetType.PUBLIC).cidrMask(24).build(),
                        SubnetConfiguration.builder().name("app").subnetType(SubnetType.PRIVATE_WITH_EGRESS).cidrMask(24).build(),
                        SubnetConfiguration.builder().name("data").subnetType(SubnetType.PRIVATE_ISOLATED).cidrMask(24).build()))
                .build();
        nat.getSecurityGroup().addIngressRule(Peer.ipv4(vpc.getVpcCidrBlock()), Port.allTraffic(),
                "Outbound traffic from the app subnets");
    }

    public Vpc vpc() {
        return vpc;
    }

    public SubnetSelection appSubnets() {
        return SubnetSelection.builder().subnetType(SubnetType.PRIVATE_WITH_EGRESS).build();
    }

    public SubnetSelection dataSubnets() {
        return SubnetSelection.builder().subnetType(SubnetType.PRIVATE_ISOLATED).build();
    }
}
