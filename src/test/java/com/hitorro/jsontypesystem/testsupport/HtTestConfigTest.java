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

import com.hitorro.jsontypesystem.schema.SchemaFileLoader;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("HtTestConfig fixture directories")
class HtTestConfigTest {

	@Test
	@DisplayName("helpers resolve to existing directories")
	void helpersReturnExistingDirs() {
		assertThat(HtTestConfig.generatorsDir()).isDirectory();
		assertThat(HtTestConfig.schemasDir()).isDirectory();
		assertThat(HtTestConfig.nativeTypesDir()).isDirectory();
	}

	@Test
	@DisplayName("each generator CSV has at least 10 distinct values")
	void generatorCsvsHaveDistinctValues() throws Exception {
		for (String name : List.of("first_names", "last_names", "email_domains", "phone_numbers", "cities",
				"streets", "product_names", "company_names", "lorem")) {
			File f = new File(HtTestConfig.generatorsDir(), name + ".csv");
			assertThat(f).as(name).isFile();
			List<String> lines = Files.readAllLines(f.toPath());
			Set<String> values = lines.stream().skip(1).map(String::trim).filter(s -> !s.isEmpty())
					.collect(Collectors.toSet());
			assertThat(values).as("distinct values in %s", name).hasSizeGreaterThanOrEqualTo(10);
		}
	}

	@Test
	@DisplayName("every schema fixture loads to the same type name as its native type")
	void schemasMatchNativeTypeNames() throws Exception {
		File[] schemas = HtTestConfig.schemasDir().listFiles((d, n) -> n.endsWith(".schema.json"));
		assertThat(schemas).isNotEmpty();
		SchemaFileLoader loader = new SchemaFileLoader();
		for (File s : schemas) {
			String config = s.getName().replace(".schema.json", "");
			File nativeFile = new File(HtTestConfig.nativeTypesDir(), config + ".json");
			assertThat(nativeFile).as("native type for %s", config).isFile();
			ObjectNode loaded = loader.loadOne(s);
			String nativeName = new tools.jackson.databind.json.JsonMapper().readTree(nativeFile).get("name").asString();
			assertThat(loaded.get("name").asString()).as(config).isEqualTo(nativeName);
		}
	}
}
