package com.cartati.issuer.card;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class PrepaidPropertiesTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(TestConfig.class);

    @TestConfiguration(proxyBeanMethods = false)
    @EnableConfigurationProperties(PrepaidProperties.class)
    static class TestConfig {
    }

    @Test
    void shouldReturnAnonymousDefaultLimit() {
        contextRunner.run(context -> {

            assertThat(context).hasNotFailed();

            PrepaidProperties properties =
                    context.getBean(PrepaidProperties.class);

            assertThat(properties.maxBalanceFor(
                    PrepaidLevel.ANONYMOUS))
                    .isEqualByComparingTo("2000.00");
        });
    }

    @Test
    void shouldReturnVerifiedDefaultLimit() {
        contextRunner.run(context -> {

            assertThat(context).hasNotFailed();

            PrepaidProperties properties =
                    context.getBean(PrepaidProperties.class);

            assertThat(properties.maxBalanceFor(
                    PrepaidLevel.VERIFIED))
                    .isEqualByComparingTo("20000.00");
        });
    }

    @Test
    void shouldAcceptCustomLimits() {
        contextRunner.withPropertyValues(
                "cartati.issuer.prepaid.anonymous-max-balance-cents=150050",
                "cartati.issuer.prepaid.verified-max-balance-cents=1000000"
        ).run(context -> {

            assertThat(context).hasNotFailed();

            PrepaidProperties properties =
                    context.getBean(PrepaidProperties.class);

            assertThat(properties.maxBalanceFor(
                    PrepaidLevel.ANONYMOUS))
                    .isEqualByComparingTo("1500.50");

            assertThat(properties.maxBalanceFor(
                    PrepaidLevel.VERIFIED))
                    .isEqualByComparingTo("10000.00");
        });
    }

    @Test
    void shouldRejectNegativeLimit() {
        contextRunner.withPropertyValues(
                "cartati.issuer.prepaid.anonymous-max-balance-cents=-100"
        ).run(context -> {

            assertThat(context).hasFailed();

            assertThat(context.getStartupFailure())
                    .hasRootCauseInstanceOf(BindValidationException.class);
        });
    }

    @Test
    void shouldRejectZeroLimit() {
        contextRunner.withPropertyValues(
                "cartati.issuer.prepaid.anonymous-max-balance-cents=0"
        ).run(context -> {

            assertThat(context).hasFailed();

            assertThat(context.getStartupFailure())
                    .hasRootCauseInstanceOf(BindValidationException.class);
        });
    }

    @Test
    void shouldRejectInconsistentLimits() {
        contextRunner.withPropertyValues(
                "cartati.issuer.prepaid.anonymous-max-balance-cents=500000",
                "cartati.issuer.prepaid.verified-max-balance-cents=200000"
        ).run(context -> {

            assertThat(context).hasFailed();

            assertThat(context.getStartupFailure())
                    .hasRootCauseInstanceOf(BindValidationException.class);
        });
    }
}