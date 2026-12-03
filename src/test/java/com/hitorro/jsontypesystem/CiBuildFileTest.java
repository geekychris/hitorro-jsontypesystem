package com.hitorro.jsontypesystem;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** The CI build file must not touch anything outside the checkout (e.g. $HOME/.m2). */
class CiBuildFileTest {

    private static final Path ROOT = Path.of(System.getProperty("user.dir"));

    @Test
    @DisplayName("cloudstack.build.yaml does not reference $HOME")
    void buildFileDoesNotWriteUnderHome() throws Exception {
        String yaml = Files.readString(ROOT.resolve("cloudstack.build.yaml"));
        assertThat(yaml).doesNotContain("HOME");
    }

    @Test
    @DisplayName("Maven runs with the committed .mvn/ci-settings.xml and a repo-local cache")
    void mavenUsesCommittedSettingsAndLocalRepo() throws Exception {
        assertThat(ROOT.resolve(".mvn/ci-settings.xml")).isRegularFile();
        String yaml = Files.readString(ROOT.resolve("cloudstack.build.yaml"));
        assertThat(yaml).contains("-s .mvn/ci-settings.xml");
        assertThat(yaml).contains("-Dmaven.repo.local=\"$PWD/.mvn-repo\"");
    }
}
