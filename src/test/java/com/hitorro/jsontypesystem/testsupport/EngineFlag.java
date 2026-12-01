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

import com.hitorro.jsontypesystem.projections.plan.ProjectionEngine;

/**
 * Saves {@code hitorro.projection.engine} and puts it back afterwards, so a test that switches
 * engines leaves a run started with {@code -Dhitorro.projection.engine=PLAN} still on PLAN.
 *
 * <pre>
 * private EngineFlag engineFlag;
 * &#64;BeforeEach void saveEngineFlag() { engineFlag = EngineFlag.save(); }
 * &#64;AfterEach void restoreEngineFlag() { engineFlag.restore(); }
 * </pre>
 */
public final class EngineFlag {

	private final String saved;

	private EngineFlag(String saved) {
		this.saved = saved;
	}

	public static EngineFlag save() {
		return new EngineFlag(System.getProperty(ProjectionEngine.PROPERTY));
	}

	public void restore() {
		if (saved == null) {
			System.clearProperty(ProjectionEngine.PROPERTY);
		} else {
			System.setProperty(ProjectionEngine.PROPERTY, saved);
		}
	}

	public static void usePlan() {
		System.setProperty(ProjectionEngine.PROPERTY, ProjectionEngine.PLAN_VALUE);
	}

	public static void useLegacy() {
		System.clearProperty(ProjectionEngine.PROPERTY);
	}
}
