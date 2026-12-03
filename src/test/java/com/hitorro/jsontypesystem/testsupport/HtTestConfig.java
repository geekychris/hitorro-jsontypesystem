/*
 * Copyright (c) 2006-2026 Chris Collins
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package com.hitorro.jsontypesystem.testsupport;

import com.hitorro.jsontypesystem.JsonTypeSystem;
import com.hitorro.jsontypesystem.SolrFieldTypes;

import java.io.File;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Shared gate for tests that need HiTorro type configuration.
 *
 * <p>Types load only from {@code $HT_BIN/config/types/*.json} (and the index kind's field types from
 * {@code $HT_BIN/config/jsonconfigs/solr_fields.json}); nothing comes from the classpath. Surefire
 * sets {@code HT_BIN} to the directory the build ran from, so a standalone checkout has no
 * configuration unless {@link HtBinFallback} has pointed {@code HT_BIN} at the golden-config test
 * fixture. Tests call {@link #assumeCoreTypes()} or {@link #assumeIndexConfig()} first, so that a
 * run where neither is available skips them with a reason instead of failing with
 * "Field.getType() is null".</p>
 */
public final class HtTestConfig {

	private HtTestConfig() {
	}

	/** {@code HT_BIN} resolved the way {@code EnvCore.getBin()} resolves it. */
	public static File configuredBin() {
		String p = System.getProperty("HT_BIN");
		if (p == null) p = System.getProperty("ht.bin");
		if (p == null) p = System.getenv("HT_BIN");
		if (p == null) p = System.getProperty("user.dir");
		return new File(p);
	}

	static boolean hasCoreTypes(File bin) {
		return new File(bin, "config/types/core_string.json").isFile();
	}

	/** Whether {@code core_string} and {@code core_mls} resolve through {@link JsonTypeSystem}. */
	public static boolean coreTypesAvailable() {
		try {
			return JsonTypeSystem.getMe().getType("core_string") != null
					&& JsonTypeSystem.getMe().getType("core_mls") != null;
		} catch (RuntimeException e) {
			return false;
		}
	}

	/** Whether {@code solr_fields.json} loaded (needed to build an "index" kind plan). */
	public static boolean solrFieldTypesAvailable() {
		try {
			return SolrFieldTypes.solrFieldTypeCache.get() != null;
		} catch (RuntimeException e) {
			return false;
		}
	}

	/** {@code config/generators} under {@code HT_BIN}, else the legacy sibling-checkout locations. */
	public static File generatorsDir() {
		return configDir("generators", "config/generators");
	}

	/** {@code config/schemas} under {@code HT_BIN}, else the legacy sibling-checkout locations. */
	public static File schemasDir() {
		return configDir("schemas", "config/schemas");
	}

	/** {@code config/types} under {@code HT_BIN}, else the legacy sibling-checkout locations. */
	public static File nativeTypesDir() {
		return configDir("types", "config/types");
	}

	/**
	 * Resolves {@code $HT_BIN/config/<name>} first, then the relative paths older checkouts used.
	 * Skips the calling test (assumption failure) when none of them exists.
	 */
	private static File configDir(String name, String legacy) {
		File[] candidates = {
				new File(configuredBin(), "config/" + name),
				new File(legacy),
				new File("hitorro-util/" + legacy),
				new File("../" + legacy),
				new File("../hitorro-util/" + legacy)
		};
		for (File c : candidates) {
			if (c.isDirectory()) return c;
		}
		assumeTrue(false, "Skipped: no config/" + name + " directory under " + configuredBin()
				+ " (HtBinFallback supplies one unless -Dhitorro.test.noFixture=true).");
		return candidates[0];
	}

	/** Skips the calling test unless the core types load. */
	public static void assumeCoreTypes() {
		assumeTrue(coreTypesAvailable(), HtTestConfig::missingCoreTypesReason);
	}

	/** Skips the calling test unless the core types and {@code solr_fields.json} both load. */
	public static void assumeIndexConfig() {
		assumeCoreTypes();
		assumeTrue(solrFieldTypesAvailable(), HtTestConfig::missingSolrFieldsReason);
	}

	/** Why an index-kind test cannot run, or {@code null} if it can. */
	public static String missingIndexConfigReason() {
		if (!coreTypesAvailable()) return missingCoreTypesReason();
		if (!solrFieldTypesAvailable()) return missingSolrFieldsReason();
		return null;
	}

	private static String missingCoreTypesReason() {
		return "Skipped: HiTorro core types (core_string, core_mls) are not in "
				+ new File(configuredBin(), "config/types") + ". Run with -DHT_BIN=<hitorro-all checkout> "
				+ "(HtBinFallback supplies a test fixture when HT_BIN has no config unless "
				+ "-Dhitorro.test.noFixture=true).";
	}

	private static String missingSolrFieldsReason() {
		return "Skipped: no solr_fields.json in " + new File(configuredBin(), "config/jsonconfigs")
				+ "; the index kind cannot build a plan without it.";
	}
}
