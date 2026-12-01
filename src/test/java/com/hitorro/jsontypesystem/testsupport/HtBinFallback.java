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

import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Supplies HiTorro type configuration to a test run that has none.
 *
 * <p>Registered through {@code META-INF/services/org.junit.platform.launcher.LauncherSessionListener},
 * so it runs once per test JVM before any test class is loaded. If {@code $HT_BIN/config/types} has
 * no {@code core_string.json} (a standalone checkout, where surefire's {@code HT_BIN} is the module
 * directory), it copies the {@code golden-config} test fixture (core and demo types,
 * {@code implementations.json}, {@code jsonconfigs/solr_fields.json}) to a temporary directory and
 * sets {@code HT_BIN} to it. If {@code HT_DATA} also lacks {@code iso639.psv} (the language table
 * {@code Iso639Table} loads), it puts the fixture copy under the same directory and sets
 * {@code HT_DATA}. This has to happen before {@code JsonTypeSystem} and {@code SolrFieldTypes}
 * load, because their caches fix the config directory at class-load time.</p>
 *
 * <p>When {@code HT_BIN} already has types (a hitorro-all checkout, or {@code -DHT_BIN=...}) it does
 * nothing, so those runs still use the real configuration. {@code -Dhitorro.test.noFixture=true}
 * turns it off, to check that tests needing configuration skip cleanly without it.</p>
 */
public class HtBinFallback implements LauncherSessionListener {

	static final String FIXTURE = "com/hitorro/jsontypesystem/golden-config";
	static final String FIXTURE_DATA = "com/hitorro/jsontypesystem/fixture-data";

	private static boolean done;

	@Override
	public void launcherSessionOpened(LauncherSession session) {
		install();
	}

	static synchronized void install() {
		if (done) {
			return;
		}
		done = true;
		if (Boolean.getBoolean("hitorro.test.noFixture")) {
			return;
		}
		File bin = HtTestConfig.configuredBin();
		if (HtTestConfig.hasCoreTypes(bin)) {
			return;
		}
		try {
			Path root = Files.createTempDirectory("hitorro-test-bin");
			copyClasspathDir(FIXTURE, root.resolve("config"));
			System.setProperty("HT_BIN", root.toString());
			System.err.println("[HtBinFallback] HT_BIN=" + bin + " has no config/types; using the "
					+ FIXTURE + " test fixture at " + root);
			File data = configuredData();
			if (!new File(data, "iso639.psv").isFile()) {
				copyClasspathDir(FIXTURE_DATA, root.resolve("data"));
				System.setProperty("HT_DATA", root.resolve("data").toString());
				System.err.println("[HtBinFallback] HT_DATA=" + data + " has no iso639.psv; using "
						+ root.resolve("data"));
			}
			Runtime.getRuntime().addShutdownHook(new Thread(() -> deleteRecursively(root)));
		} catch (Exception e) {
			System.err.println("[HtBinFallback] could not set up the test fixture, tests that need "
					+ "type config will skip: " + e);
		}
	}

	/** {@code HT_DATA} resolved the way {@code EnvCore.getData()} resolves it. */
	private static File configuredData() {
		String p = System.getProperty("HT_DATA");
		if (p == null) p = System.getProperty("ht.data");
		if (p == null) p = System.getenv("HT_DATA");
		if (p != null) return new File(p);
		String home = System.getProperty("HT_HOME");
		if (home == null) home = System.getProperty("ht.home");
		if (home == null) home = System.getenv("HT_HOME");
		if (home == null) home = System.getProperty("user.dir");
		return new File(home, "data");
	}

	static void copyClasspathDir(String resource, Path to) throws Exception {
		URL url = HtBinFallback.class.getClassLoader().getResource(resource);
		if (url == null) {
			throw new IOException("classpath resource not found: " + resource);
		}
		URI uri = url.toURI();
		if ("jar".equals(uri.getScheme())) {
			try (FileSystem fs = FileSystems.newFileSystem(uri, Map.of())) {
				copyTree(fs.getPath(resource), to);
			}
		} else {
			copyTree(Paths.get(uri), to);
		}
	}

	private static void copyTree(Path from, Path to) throws IOException {
		try (Stream<Path> files = Files.walk(from)) {
			for (Path f : (Iterable<Path>) files::iterator) {
				Path target = to.resolve(from.relativize(f).toString());
				if (Files.isDirectory(f)) {
					Files.createDirectories(target);
				} else {
					Files.copy(f, target);
				}
			}
		}
	}

	private static void deleteRecursively(Path root) {
		try (Stream<Path> files = Files.walk(root)) {
			files.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
		} catch (IOException ignored) {
			// temp dir; best effort
		}
	}
}
