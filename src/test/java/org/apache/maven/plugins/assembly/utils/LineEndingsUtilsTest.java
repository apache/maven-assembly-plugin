/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.maven.plugins.assembly.utils;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.commons.io.IOUtils;
import org.apache.maven.plugins.assembly.format.AssemblyFormattingException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LineEndingsUtilsTest {

    private static final String CRLF = "\r\n";

    private static final String LF = "\n";

    @TempDir
    private Path tempDir;

    @Test
    void shouldWorkCauseWeTestJdkEnumConversion() {
        LineEndings lineEnding = LineEndings.valueOf("windows");
        assertEquals(CRLF, lineEnding.getLineEndingCharacters());
    }

    @Test
    void shouldReturnDosLineEnding() {
        assertEquals(CRLF, LineEndings.windows.getLineEndingCharacters());
        assertEquals(CRLF, LineEndings.dos.getLineEndingCharacters());
        assertEquals(CRLF, LineEndings.crlf.getLineEndingCharacters());
    }

    @Test
    void shouldReturnUnixLineEnding() {
        assertEquals(LF, LineEndings.unix.getLineEndingCharacters());
        assertEquals(LF, LineEndings.lf.getLineEndingCharacters());
    }

    @Test
    void shouldReturnNullAsLineEndingForKeep() {
        assertNull(LineEndings.keep.getLineEndingCharacters());
    }

    @Test
    void getLineEndingCharsShouldReturnDosLineEnding() throws Exception {
        assertEquals("\r\n", LineEndingsUtils.getLineEndingCharacters("windows"));
        assertEquals("\r\n", LineEndingsUtils.getLineEndingCharacters("dos"));
        assertEquals("\r\n", LineEndingsUtils.getLineEndingCharacters("crlf"));
    }

    @Test
    void getLineEndingCharsShouldReturnUnixLineEnding() throws Exception {
        assertEquals("\n", LineEndingsUtils.getLineEndingCharacters("unix"));
        assertEquals("\n", LineEndingsUtils.getLineEndingCharacters("lf"));
    }

    @Test
    void getLineEndingCharsShouldReturnNullLineEnding() throws Exception {
        assertNull(LineEndingsUtils.getLineEndingCharacters("keep"));
    }

    @Test
    void getLineEndingCharsShouldThrowFormattingExceptionWithInvalidHint() {
        assertThrows(AssemblyFormattingException.class, () -> LineEndingsUtils.getLineEndingCharacters("invalid"));
    }

    @Test
    void convertLineEndingsShouldReplaceLFWithCRLF() throws Exception {
        String test = "This is a \ntest.";
        String check = "This is a \r\ntest.";

        testConversion(test, check, LineEndings.crlf, null);
    }

    @Test
    void convertLineEndingsShouldReplaceLFWithCRLFAtEOF() throws Exception {
        String test = "This is a \ntest.\n";
        String check = "This is a \r\ntest.\r\n";

        testConversion(test, check, LineEndings.crlf, null);
    }

    @Test
    void convertLineEndingsShouldReplaceCRLFWithLF() throws Exception {
        String test = "This is a \r\ntest.";
        String check = "This is a \ntest.";

        testConversion(test, check, LineEndings.lf, null);
    }

    @Test
    void convertLineEndingsShouldReplaceCRLFWithLFAtEOF() throws Exception {
        String test = "This is a \r\ntest.\r\n";
        String check = "This is a \ntest.\n";

        testConversion(test, check, LineEndings.lf, null);
    }

    @Test
    void convertLineEndingsShouldReplaceLFWithLF() throws Exception {
        String test = "This is a \ntest.";
        String check = "This is a \ntest.";

        testConversion(test, check, LineEndings.lf, null);
    }

    @Test
    void convertLineEndingsShouldReplaceLFWithLFAtEOF() throws Exception {
        String test = "This is a \ntest.\n";
        String check = "This is a \ntest.\n";

        testConversion(test, check, LineEndings.lf, null);
    }

    @Test
    void convertLineEndingsShouldReplaceCRLFWithCRLF() throws Exception {
        String test = "This is a \r\ntest.";
        String check = "This is a \r\ntest.";

        testConversion(test, check, LineEndings.crlf, null);
    }

    @Test
    void convertLineEndingsShouldReplaceCRLFWithCRLFAtEOF() throws Exception {
        String test = "This is a \r\ntest.\r\n";
        String check = "This is a \r\ntest.\r\n";

        testConversion(test, check, LineEndings.crlf, null);
    }

    @Test
    void convertLineEndingsLFToCRLFNoEOFForceEOF() throws Exception {
        String test = "This is a \ntest.";
        String check = "This is a \r\ntest.\r\n";

        testConversion(test, check, LineEndings.crlf, true);
    }

    @Test
    void convertLineEndingsLFToCRLFWithEOFForceEOF() throws Exception {
        String test = "This is a \ntest.\n";
        String check = "This is a \r\ntest.\r\n";

        testConversion(test, check, LineEndings.crlf, true);
    }

    @Test
    void convertLineEndingsLFToCRLFNoEOFStripEOF() throws Exception {
        String test = "This is a \ntest.";
        String check = "This is a \r\ntest.";

        testConversion(test, check, LineEndings.crlf, false);
    }

    @Test
    void convertLineEndingsLFToCRLFWithEOFStripEOF() throws Exception {
        String test = "This is a \ntest.\n";
        String check = "This is a \r\ntest.";

        testConversion(test, check, LineEndings.crlf, false);
    }

    @Test
    void convertLineEndingsCRLFToLFNoEOFForceEOF() throws Exception {
        String test = "This is a \r\ntest.";
        String check = "This is a \ntest.\n";

        testConversion(test, check, LineEndings.lf, true);
    }

    @Test
    void convertLineEndingsCRLFToLFWithEOFForceEOF() throws Exception {
        String test = "This is a \r\ntest.\r\n";
        String check = "This is a \ntest.\n";

        testConversion(test, check, LineEndings.lf, true);
    }

    @Test
    void convertLineEndingsCRLFToLFNoEOFStripEOF() throws Exception {
        String test = "This is a \r\ntest.";
        String check = "This is a \ntest.";

        testConversion(test, check, LineEndings.lf, false);
    }

    @Test
    void convertLineEndingsCRLFToLFWithEOFStripEOF() throws Exception {
        String test = "This is a \r\ntest.\r\n";
        String check = "This is a \ntest.";

        testConversion(test, check, LineEndings.lf, false);
    }

    @Test
    void lineEndingConverterReadsTheSourceInBlocks() throws Exception {
        assertSourceIsReadInBlocks(LineEndings.unix);
        assertSourceIsReadInBlocks(LineEndings.windows);
    }

    private static void assertSourceIsReadInBlocks(LineEndings lineEndings) throws IOException {
        AtomicInteger reads = new AtomicInteger();
        InputStream source =
                new FilterInputStream(new ByteArrayInputStream("a\r\nb\nc".getBytes(StandardCharsets.UTF_8))) {
                    @Override
                    public int read() throws IOException {
                        reads.incrementAndGet();
                        return super.read();
                    }
                };

        try (InputStream converted = LineEndingsUtils.lineEndingConverter(source, lineEndings)) {
            String eol = lineEndings.getLineEndingCharacters();
            assertEquals("a" + eol + "b" + eol + "c", IOUtils.toString(converted, StandardCharsets.UTF_8));
        }
        assertEquals(0, reads.get(), "single-byte reads");
    }

    private void testConversion(String test, String check, LineEndings lineEndingChars, Boolean eof)
            throws IOException {
        Path source = Files.createFile(tempDir.resolve("line-conversion-test-in"));
        Path dest = Files.createFile(tempDir.resolve("line-conversion-test-out"));

        try (StringReader sourceReader = new StringReader(test);
                BufferedWriter sourceWriter = Files.newBufferedWriter(source, Charset.defaultCharset())) {
            IOUtils.copy(sourceReader, sourceWriter);
        }

        // Using platform encoding for the conversion tests in this class is OK
        LineEndingsUtils.convertLineEndings(source.toFile(), dest.toFile(), lineEndingChars, eof, null);

        try (BufferedReader destReader = Files.newBufferedReader(dest, Charset.defaultCharset());
                StringWriter destWriter = new StringWriter()) {
            IOUtils.copy(destReader, destWriter);
            assertEquals(check, destWriter.toString());
        }
    }
}
