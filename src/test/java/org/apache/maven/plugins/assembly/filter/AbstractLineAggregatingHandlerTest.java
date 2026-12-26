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
package org.apache.maven.plugins.assembly.filter;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import org.apache.commons.io.IOUtils;
import org.codehaus.plexus.archiver.ArchiverException;
import org.codehaus.plexus.archiver.diags.NoOpArchiver;
import org.codehaus.plexus.archiver.zip.ZipArchiver;
import org.codehaus.plexus.components.io.fileselectors.FileInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AbstractLineAggregatingHandlerTest {

    @Test
    void updateOnlyShouldCompareTheMergedServices(@TempDir Path directory) throws IOException {
        Path archive = directory.resolve("services.zip");
        String name = "META-INF/services/example.Service";
        FileTime original = FileTime.fromMillis(1_600_000_000_000L);
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            ZipEntry entry = new ZipEntry(name);
            entry.setLastModifiedTime(original);
            zip.putNextEntry(entry);
            zip.write("example.First\n".getBytes(StandardCharsets.UTF_8));
        }
        Files.setLastModifiedTime(archive, original);

        updateArchive(archive, Collections.singletonMap(name, Collections.singletonList("example.First")));
        assertEquals(original, Files.getLastModifiedTime(archive));

        // Also detect a replacement of the same size.
        setFutureTimestamp(archive);
        updateArchive(archive, Collections.singletonMap(name, Collections.singletonList("example.Other")));
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            assertEquals(
                    "example.Other\n",
                    IOUtils.toString(zip.getInputStream(zip.getEntry(name)), StandardCharsets.UTF_8));
        }
    }

    @Test
    void updateOnlyShouldRemoveAServiceNoLongerInTheAssembly(@TempDir Path directory) throws IOException {
        Path archive = directory.resolve("services.zip");
        Map<String, List<String>> services = new HashMap<>();
        String retained = "META-INF/services/example.Retained";
        String removed = "META-INF/services/example.Removed";
        services.put(retained, Collections.singletonList("example.First"));
        services.put(removed, Collections.singletonList("example.Second"));
        updateArchive(archive, services);
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            assertNotNull(zip.getEntry(removed));
        }

        setFutureTimestamp(archive);
        services.remove(removed);
        updateArchive(archive, services);
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            assertNotNull(zip.getEntry(retained));
            assertNull(zip.getEntry(removed));
        }
    }

    // A newer archive ensures the temporary file's creation time alone cannot trigger a rebuild.
    private static void setFutureTimestamp(Path archive) throws IOException {
        Files.setLastModifiedTime(
                archive, FileTime.fromMillis(System.currentTimeMillis() + TimeUnit.HOURS.toMillis(1)));
    }

    private static void updateArchive(Path archive, Map<String, List<String>> services) throws IOException {
        MetaInfServicesHandler handler = new MetaInfServicesHandler();
        handler.setCatalog(services);
        ZipArchiver archiver = new ZipArchiver();
        archiver.setDestFile(archive.toFile());
        archiver.setForced(false);
        handler.finalizeArchiveCreation(archiver);
        archiver.createArchive();
    }

    @Test
    void addToArchiveShouldPropagateIOExceptionWhenAggregationWriteFails() {
        final AbstractLineAggregatingHandler handler = new AbstractLineAggregatingHandler() {
            @Override
            protected String getOutputPathPrefix(final FileInfo fileInfo) {
                return "";
            }

            @Override
            protected boolean fileMatches(final FileInfo fileInfo) {
                return false;
            }

            @Override
            protected OutputStream newAggregationOutputStream(final Path path) {
                return new OutputStream() {
                    @Override
                    public void write(final int b) throws IOException {
                        throw new IOException("simulated write failure");
                    }

                    @Override
                    public void write(final byte[] b, final int off, final int len) throws IOException {
                        throw new IOException("simulated write failure");
                    }
                };
            }
        };

        handler.setCatalog(Collections.singletonMap(
                "META-INF/services/example.Service", Collections.singletonList("com.example.Service")));

        assertThrows(ArchiverException.class, () -> handler.finalizeArchiveCreation(new NoOpArchiver()));
    }
}
