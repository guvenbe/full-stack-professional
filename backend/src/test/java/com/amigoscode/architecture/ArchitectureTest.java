package com.amigoscode.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.RestController;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION;

/**
 * Architecture rules as executable tests (ArchUnit). They read the compiled
 * classes, so a violating import fails the build.
 */
@AnalyzeClasses(packages = "com.amigoscode", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule controllersDoNotTalkToPersistenceDirectly =
            noClasses().that().areAnnotatedWith(RestController.class)
                    .should().dependOnClassesThat().haveSimpleNameEndingWith("Dao")
                    .orShould().dependOnClassesThat().haveSimpleNameEndingWith("Repository")
                    .orShould().dependOnClassesThat().resideInAPackage("org.springframework.jdbc..")
                    .because("controllers go through services; persistence is a service concern");

    @ArchTest
    static final ArchRule onlyTheOutboxTalksToKafka =
            noClasses().that().resideOutsideOfPackage("com.amigoscode.outbox..")
                    .should().dependOnClassesThat().resideInAnyPackage(
                            "org.springframework.kafka..", "org.apache.kafka..")
                    .because("events reach Kafka only through the transactional outbox relay");

    @ArchTest
    static final ArchRule outboxIsGenericInfrastructure =
            noClasses().that().resideInAPackage("com.amigoscode.outbox..")
                    .should().dependOnClassesThat().resideInAPackage("com.amigoscode.customer..")
                    .because("the outbox must not know about the customer domain");

    @ArchTest
    static final ArchRule servicesDoNotDependOnTheWebLayer =
            noClasses().that().areAnnotatedWith(Service.class)
                    .should().dependOnClassesThat().areAnnotatedWith(RestController.class)
                    .because("dependencies point inwards: web → service, never service → web");

    @ArchTest
    static final ArchRule noFieldInjection = NO_CLASSES_SHOULD_USE_FIELD_INJECTION;
}
