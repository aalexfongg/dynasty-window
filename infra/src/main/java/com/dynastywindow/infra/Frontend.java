package com.dynastywindow.infra;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import software.amazon.awscdk.Duration;
import software.amazon.awscdk.RemovalPolicy;
import software.amazon.awscdk.services.cloudfront.AllowedMethods;
import software.amazon.awscdk.services.cloudfront.BehaviorOptions;
import software.amazon.awscdk.services.cloudfront.CacheCookieBehavior;
import software.amazon.awscdk.services.cloudfront.CacheHeaderBehavior;
import software.amazon.awscdk.services.cloudfront.CachePolicy;
import software.amazon.awscdk.services.cloudfront.CacheQueryStringBehavior;
import software.amazon.awscdk.services.cloudfront.Distribution;
import software.amazon.awscdk.services.cloudfront.FunctionAssociation;
import software.amazon.awscdk.services.cloudfront.FunctionCode;
import software.amazon.awscdk.services.cloudfront.FunctionEventType;
import software.amazon.awscdk.services.cloudfront.FunctionRuntime;
import software.amazon.awscdk.services.cloudfront.HttpVersion;
import software.amazon.awscdk.services.cloudfront.OriginRequestPolicy;
import software.amazon.awscdk.services.cloudfront.PriceClass;
import software.amazon.awscdk.services.cloudfront.ResponseHeadersPolicy;
import software.amazon.awscdk.services.cloudfront.ViewerProtocolPolicy;
import software.amazon.awscdk.services.cloudfront.origins.FunctionUrlOrigin;
import software.amazon.awscdk.services.cloudfront.origins.FunctionUrlOriginWithOACProps;
import software.amazon.awscdk.services.cloudfront.origins.S3BucketOrigin;
import software.amazon.awscdk.services.lambda.IFunctionUrl;
import software.amazon.awscdk.services.s3.BlockPublicAccess;
import software.amazon.awscdk.services.s3.Bucket;
import software.amazon.awscdk.services.s3.BucketEncryption;
import software.amazon.awscdk.services.s3.deployment.BucketDeployment;
import software.amazon.awscdk.services.s3.deployment.CacheControl;
import software.amazon.awscdk.services.s3.deployment.Source;
import software.constructs.Construct;

/**
 * The React app in a private S3 bucket behind CloudFront, with {@code /api/*} (and the Swagger UI) forwarded to the
 * API's Lambda Function URL and {@code /assistant/*} to the trade assistant's. Serving both from one domain means the frontend calls {@code /api} exactly as it does in development,
 * with no CORS and no API URL baked into the build.
 */
public class Frontend extends Construct {

    /** Client-side routes like {@code /leagues/123} have no file in S3; serve the app shell for them. */
    static final String SPA_ROUTING = """
            function handler(event) {
              var request = event.request;
              var last = request.uri.split('/').pop();
              if (last.indexOf('.') === -1) {
                request.uri = '/index.html';
              }
              return request;
            }
            """;

    private final Bucket bucket;
    private final Distribution distribution;

    public Frontend(Construct scope, String id, Path webDist, IFunctionUrl apiUrl, IFunctionUrl assistantUrl) {
        super(scope, id);
        bucket = Bucket.Builder.create(this, "Site")
                .blockPublicAccess(BlockPublicAccess.BLOCK_ALL)
                .encryption(BucketEncryption.S3_MANAGED)
                .enforceSsl(true)
                // Only build output lives here; every deploy re-uploads it.
                .removalPolicy(RemovalPolicy.DESTROY)
                .autoDeleteObjects(true)
                .build();

        // Never cached (the API does its own caching and reports data age), but compressed at the edge: a projection
        // is about 220 KB of JSON and 20 KB gzipped. CloudFront only compresses under a policy that allows caching,
        // so this one honors the origin's Cache-Control (the API sends none) with a default TTL of zero.
        CachePolicy apiPolicy = CachePolicy.Builder.create(this, "ApiCachePolicy")
                .comment("Dynasty Window API: no caching, edge compression")
                .defaultTtl(Duration.seconds(0))
                .minTtl(Duration.seconds(0))
                .maxTtl(Duration.seconds(1))
                .queryStringBehavior(CacheQueryStringBehavior.all())
                .headerBehavior(CacheHeaderBehavior.none())
                .cookieBehavior(CacheCookieBehavior.none())
                .enableAcceptEncodingGzip(true)
                .enableAcceptEncodingBrotli(true)
                .build();
        BehaviorOptions api = BehaviorOptions.builder()
                // Origin access control signs each request, so the Function URL (AWS_IAM auth) only answers CloudFront.
                .origin(FunctionUrlOrigin.withOriginAccessControl(apiUrl, FunctionUrlOriginWithOACProps.builder()
                        .readTimeout(Duration.seconds(30))
                        .build()))
                .viewerProtocolPolicy(ViewerProtocolPolicy.HTTPS_ONLY)
                // The API is read-only. GET and HEAD also keep origin access control simple: signed POSTs to a
                // Function URL would need the client to send a body hash.
                .allowedMethods(AllowedMethods.ALLOW_GET_HEAD_OPTIONS)
                .cachePolicy(apiPolicy)
                .originRequestPolicy(OriginRequestPolicy.ALL_VIEWER_EXCEPT_HOST_HEADER)
                .compress(true)
                .build();

        // The trade assistant streams server-sent events and takes POSTs. Never cached or compressed (compression
        // would buffer the stream). Origin access control needs the browser to send the body's SHA-256 with each
        // POST (x-amz-content-sha256), which the web client does. 60 seconds is the longest CloudFront waits for the
        // next bytes without a quota increase; the assistant streams progress events well within that.
        BehaviorOptions assistant = BehaviorOptions.builder()
                .origin(FunctionUrlOrigin.withOriginAccessControl(assistantUrl, FunctionUrlOriginWithOACProps.builder()
                        .readTimeout(Duration.seconds(60))
                        .build()))
                .viewerProtocolPolicy(ViewerProtocolPolicy.HTTPS_ONLY)
                .allowedMethods(AllowedMethods.ALLOW_ALL)
                .cachePolicy(CachePolicy.CACHING_DISABLED)
                .originRequestPolicy(OriginRequestPolicy.ALL_VIEWER_EXCEPT_HOST_HEADER)
                .compress(false)
                .build();

        distribution = Distribution.Builder.create(this, "Cdn")
                .comment("Dynasty Window")
                .defaultRootObject("index.html")
                .priceClass(PriceClass.PRICE_CLASS_100)
                .httpVersion(HttpVersion.HTTP2_AND_3)
                .defaultBehavior(BehaviorOptions.builder()
                        .origin(S3BucketOrigin.withOriginAccessControl(bucket))
                        .viewerProtocolPolicy(ViewerProtocolPolicy.REDIRECT_TO_HTTPS)
                        .cachePolicy(CachePolicy.CACHING_OPTIMIZED)
                        .responseHeadersPolicy(ResponseHeadersPolicy.SECURITY_HEADERS)
                        .compress(true)
                        .functionAssociations(List.of(FunctionAssociation.builder()
                                .eventType(FunctionEventType.VIEWER_REQUEST)
                                .function(software.amazon.awscdk.services.cloudfront.Function.Builder.create(this, "SpaRouting")
                                        .comment("Serve index.html for client-side routes")
                                        .runtime(FunctionRuntime.JS_2_0)
                                        .code(FunctionCode.fromInline(SPA_ROUTING))
                                        .build())
                                .build()))
                        .build())
                .additionalBehaviors(new TreeMap<>(Map.of(
                        "/api/*", api,
                        "/assistant/*", assistant,
                        "/swagger-ui*", api,
                        "/v3/api-docs*", api)))
                .build();

        // Vite fingerprints everything under assets/, so those files can be cached forever. index.html and the
        // other top-level files must be revalidated so a deploy shows up right away.
        BucketDeployment.Builder.create(this, "DeployAssets")
                .sources(List.of(Source.asset(webDist.toString())))
                .include(List.of("assets/*"))
                .exclude(List.of("*"))
                .cacheControl(List.of(CacheControl.fromString("public, max-age=31536000, immutable")))
                .destinationBucket(bucket)
                .prune(false)
                .memoryLimit(512)
                .build();
        BucketDeployment.Builder.create(this, "DeployShell")
                .sources(List.of(Source.asset(webDist.toString())))
                .exclude(List.of("assets/*"))
                .cacheControl(List.of(CacheControl.fromString("public, max-age=0, must-revalidate")))
                .destinationBucket(bucket)
                .prune(false)
                .distribution(distribution)
                .distributionPaths(List.of("/*"))
                .memoryLimit(512)
                .build();
    }

    public Bucket bucket() {
        return bucket;
    }

    public Distribution distribution() {
        return distribution;
    }
}
