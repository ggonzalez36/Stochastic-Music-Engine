package com.algorithmic.music;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/**
 * Checks the ports-and-adapters boundaries on the compiled production classes, so a violation
 * fails the build instead of waiting for a code review.
 *
 * <p>Layout: the entry points ({@code Main}, {@code RenderMain}, {@code LiveMain}) sit in the root
 * package and wire adapters into the core; {@code adapter} holds every Java Sound dependency;
 * everything else is the core and talks to the outside only through {@code port}.
 */
class ArchitectureTest {

    private static final String ROOT = "com.algorithmic.music";
    private static final String ADAPTERS = ROOT + ".adapter..";

    private static final JavaClasses PRODUCTION = new ClassFileImporter()
        .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
        .importPackages(ROOT);

    @Test
    void onlyAdaptersUseJavaSound() {
        noClasses().that().resideOutsideOfPackage(ADAPTERS)
            .should().dependOnClassesThat().resideInAPackage("javax.sound..")
            .because("MIDI and audio I/O belong in adapters behind ports")
            .check(PRODUCTION);
    }

    @Test
    void coreDependsNeitherOnAdaptersNorOnEntryPoints() {
        noClasses().that().resideOutsideOfPackages(ROOT, ADAPTERS)
            .should().dependOnClassesThat().resideInAPackage(ADAPTERS)
            .orShould().dependOnClassesThat().resideInAPackage(ROOT)
            .because("only the entry points choose and wire adapters")
            .check(PRODUCTION);
    }

    @Test
    void portsOnlyUseTheDomainAndTheJdk() {
        classes().that().resideInAPackage(ROOT + ".port..")
            .should().onlyDependOnClassesThat().resideInAnyPackage(ROOT + ".port..", ROOT + ".domain..", "java..")
            .check(PRODUCTION);
    }

    @Test
    void domainOnlyUsesTheJdk() {
        classes().that().resideInAPackage(ROOT + ".domain..")
            .should().onlyDependOnClassesThat().resideInAnyPackage(ROOT + ".domain..", "java..")
            .check(PRODUCTION);
    }

    @Test
    void packagesAreFreeOfCycles() {
        slices().matching(ROOT + ".(*)..").should().beFreeOfCycles().check(PRODUCTION);
    }
}
