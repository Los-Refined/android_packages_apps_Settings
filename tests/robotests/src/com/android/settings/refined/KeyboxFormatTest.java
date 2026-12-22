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

import android.util.Base64;

import org.junit.Test;
import org.junit.runner.RunWith;

import org.robolectric.RobolectricTestRunner;

import java.nio.charset.StandardCharsets;

@RunWith(RobolectricTestRunner.class)
public class KeyboxFormatTest {
    private static final String XML = "<AndroidAttestation><Keybox DeviceID=\"user\">"
            + "</Keybox></AndroidAttestation>";

    @Test
    public void extractCapture_acceptsXmlWithDeclarationAndMultilineComment() throws Exception {
        String capture = "<?xml version=\"1.0\"?>\n<!--\n  user supplied keybox\n-->\n" + XML;

        assertThat(new String(KeyboxFetcher.extractCapture(
                capture.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8))
                .isEqualTo(XML);
    }

    @Test
    public void extractCapture_acceptsXmlLargerThanLegacyCaptureLimit() throws Exception {
        StringBuilder capture = new StringBuilder("<!--\n");
        for (int i = 0; i < 300_000; i++) capture.append('x');
        capture.append("\n-->\n").append(XML);

        assertThat(KeyboxFetcher.extractCapture(
                capture.toString().getBytes(StandardCharsets.UTF_8))).isEqualTo(XML);
    }

    @Test
    public void decode_acceptsRawAndBase64XmlWithCopyMarkers() {
        String marked = "\uFEFF\u200B" + XML;

        assertThat(KeyboxInspector.decode(marked)).isEqualTo(XML);
        assertThat(KeyboxInspector.decode(Base64.encodeToString(
                marked.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP))).isEqualTo(XML);
    }

    @Test
    public void sourceValidation_requiresHttpsWithoutCredentialsOrFragment() {
        assertThat(KeyboxFetcher.isValidSource("https://example.com/keybox.xml")).isTrue();
        assertThat(KeyboxFetcher.isValidSource("http://example.com/keybox.xml")).isFalse();
        assertThat(KeyboxFetcher.isValidSource("https://user:password@example.com/keybox.xml"))
                .isFalse();
        assertThat(KeyboxFetcher.isValidSource("https://example.com/keybox.xml#fragment"))
                .isFalse();
    }
}
