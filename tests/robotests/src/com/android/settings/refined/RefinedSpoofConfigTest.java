/*
 * Copyright (C) 2026 The Los-Refined Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.settings.refined;

import static com.google.common.truth.Truth.assertThat;

import org.junit.Test;
import org.junit.runner.RunWith;

import org.robolectric.RobolectricTestRunner;

/** Unit coverage for the EvoX-compatible payload validation used by Refined Settings. */
@RunWith(RobolectricTestRunner.class)
public class RefinedSpoofConfigTest {
    @Test
    public void normalizeTargets_acceptsFrameworkTextAndJsonModes() throws Exception {
        assertThat(RefinedSpoofConfig.normalizeTargets(
                "com.google.android.gms\ncom.example.game?\n# comment"))
                .contains("com.example.game?");
        assertThat(RefinedSpoofConfig.normalizeTargets(
                "[{\"package\":\"com.example.game\",\"mode\":\"LEAF_HACK\"}]"))
                .contains("LEAF_HACK");
    }

    @Test
    public void normalizeTargets_rejectsInvalidPackage() {
        try {
            RefinedSpoofConfig.normalizeTargets("not a package");
        } catch (Exception expected) {
            return;
        }
        throw new AssertionError("invalid target was accepted");
    }

    @Test
    public void normalizeGameProps_requiresScalarProperties() throws Exception {
        String valid = "{\"enabled\":true,\"games\":{\"com.example.game\":{"
                + "\"MODEL\":\"Gaming\",\"FPS\":120}}}";
        assertThat(RefinedSpoofConfig.normalizeGameProps(valid)).contains("com.example.game");

        try {
            RefinedSpoofConfig.normalizeGameProps(
                    "{\"games\":{\"com.example.game\":{\"MODEL\":{}}}}");
        } catch (Exception expected) {
            return;
        }
        throw new AssertionError("nested game property was accepted");
    }

    @Test
    public void normalizePatch_acceptsFrameworkNoSentinel() throws Exception {
        assertThat(RefinedSpoofConfig.normalizePatch("no")).isEqualTo("no");
    }

    @Test
    public void normalizeTensorTargets_deduplicatesCommaAndLineSeparatedPackages() throws Exception {
        assertThat(RefinedSpoofConfig.normalizeTensorTargets(
                "com.example.ai, com.example.ai\ncom.google.android.apps.photos"))
                .isEqualTo("com.example.ai,com.google.android.apps.photos");
    }

    @Test
    public void normalizeTensorTargets_rejectsInvalidPackage() {
        try {
            RefinedSpoofConfig.normalizeTensorTargets("com.example.ai;bad");
        } catch (Exception expected) {
            return;
        }
        throw new AssertionError("invalid Tensor target was accepted");
    }
}
