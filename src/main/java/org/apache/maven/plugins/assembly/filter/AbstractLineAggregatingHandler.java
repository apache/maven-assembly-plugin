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

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.commons.io.IOUtils;
import org.apache.maven.plugins.assembly.utils.AssemblyFileUtils;
import org.codehaus.plexus.archiver.ArchiveEntry;
import org.codehaus.plexus.archiver.Archiver;
import org.codehaus.plexus.archiver.ArchiverException;
import org.codehaus.plexus.archiver.ResourceIterator;
import org.codehaus.plexus.archiver.UnArchiver;
import org.codehaus.plexus.archiver.zip.AbstractZipArchiver;
import org.codehaus.plexus.archiver.zip.PlexusArchiverZipFileResourceCollection;
import org.codehaus.plexus.components.io.fileselectors.FileInfo;
import org.codehaus.plexus.components.io.resources.PlexusIoResource;

abstract class AbstractLineAggregatingHandler implements ContainerDescriptorHandler {

    private Map<String, List<String>> catalog = new HashMap<>();

    private boolean excludeOverride = false;

    protected abstract String getOutputPathPrefix(FileInfo fileInfo);

    protected abstract boolean fileMatches(FileInfo fileInfo);

    String getEncoding() {
        return "UTF-8";
    }

    /**
     * Creates the output stream the aggregated lines are written to.
     *
     * @param path the path of the temporary file the aggregated content is written to
     * @return the output stream to write the aggregated content to
     * @throws IOException if the output stream cannot be created
     */
    OutputStream newAggregationOutputStream(final Path path) throws IOException {
        return Files.newOutputStream(path);
    }

    @Override
    public void finalizeArchiveCreation(final Archiver archiver) {
        boolean updateZip = archiver instanceof AbstractZipArchiver
                && !archiver.isForced()
                && archiver.getDestFile() != null
                && archiver.getDestFile().isFile();
        Set<String> directEntries = new HashSet<>();

        // this will prompt the isSelected() call, below, for all resources added to the archive.
        // FIXME: This needs to be corrected in the AbstractArchiver, where
        // runArchiveFinalizers() is called before regular resources are added...
        // which is done because the manifest needs to be added first, and the
        // manifest-creation component is a finalizer in the assembly plugin...
        for (final ResourceIterator it = archiver.getResources(); it.hasNext(); ) {
            ArchiveEntry entry = it.next();
            if (updateZip && entry.getType() == ArchiveEntry.FILE) {
                directEntries.add(entry.getName().replace(File.separatorChar, '/'));
            }
        }

        Map<String, File> files = writeAggregates();
        if (updateZip) {
            checkForUpdates((AbstractZipArchiver) archiver, files, directEntries);
        }
        excludeOverride = true;
        try {
            files.forEach((name, file) -> archiver.addFile(file, name));
        } finally {
            excludeOverride = false;
        }
    }

    private Map<String, File> writeAggregates() {
        Map<String, File> files = new LinkedHashMap<>();
        for (final Map.Entry<String, List<String>> entry : catalog.entrySet()) {
            final String name = entry.getKey();
            final String fname = new File(name).getName();

            File f;
            try {
                f = Files.createTempFile("assembly-" + fname, ".tmp").toFile();
                f.deleteOnExit();

                try (OutputStreamWriter writer =
                        new OutputStreamWriter(newAggregationOutputStream(f.toPath()), getEncoding())) {
                    for (final String line : entry.getValue()) {
                        writer.write(line);
                        writer.write('\n');
                    }
                }
            } catch (final IOException e) {
                throw new ArchiverException(
                        "Error adding aggregated content for: " + fname + " to finalize archive creation. Reason: "
                                + e.getMessage(),
                        e);
            }

            files.put(name, f);
        }

        return files;
    }

    private void checkForUpdates(
            final AbstractZipArchiver archiver, final Map<String, File> files, final Set<String> directEntries) {
        try {
            // Filtering and removed inputs can change a service descriptor without a newer source file.
            if (!matchesArchive(archiver, files, directEntries)) {
                archiver.setForced(true);
                return;
            }
            // Do not let freshly created temporary files defeat the archiver's timestamp check.
            FileTime timestamp =
                    Files.getLastModifiedTime(archiver.getDestFile().toPath());
            for (File file : files.values()) {
                Files.setLastModifiedTime(file.toPath(), timestamp);
            }
        } catch (final IOException e) {
            // Rebuild if we cannot establish that the aggregated files are unchanged.
            archiver.setForced(true);
        }
    }

    private boolean matchesArchive(
            final AbstractZipArchiver archiver, final Map<String, File> files, final Set<String> directEntries)
            throws IOException {
        PlexusArchiverZipFileResourceCollection previous = new PlexusArchiverZipFileResourceCollection();
        previous.setFile(archiver.getDestFile());
        if (archiver.getEncoding() != null) {
            previous.setEncoding(Charset.forName(archiver.getEncoding()));
        }

        Map<String, File> remaining = new HashMap<>();
        files.forEach((name, file) -> remaining.put(name.replace(File.separatorChar, '/'), file));
        Iterator<PlexusIoResource> entries = previous.getResources();
        try (Closeable ignored = entries instanceof Closeable ? (Closeable) entries : null) {
            while (entries.hasNext()) {
                PlexusIoResource entry = entries.next();
                if (!entry.isFile() || !fileMatches(entry)) {
                    continue;
                }
                File file = remaining.remove(entry.getName());
                // A file mapped directly into META-INF/services bypasses the aggregation selector.
                if (file == null && directEntries.contains(entry.getName())) {
                    continue;
                }
                if (file == null || file.length() != entry.getSize()) {
                    return false;
                }
                try (InputStream current = Files.newInputStream(file.toPath());
                        InputStream archived = entry.getContents()) {
                    if (!IOUtils.contentEquals(current, archived)) {
                        return false;
                    }
                }
            }
        }
        return remaining.isEmpty();
    }

    @Override
    public void finalizeArchiveExtraction(final UnArchiver unArchiver) {}

    @Override
    public List<String> getVirtualFiles() {
        return new ArrayList<>(catalog.keySet());
    }

    @Override
    public boolean isSelected(final FileInfo fileInfo) throws IOException {
        if (excludeOverride) {
            return true;
        }

        String name = AssemblyFileUtils.normalizeFileInfo(fileInfo);

        if (fileInfo.isFile() && fileMatches(fileInfo)) {
            name = getOutputPathPrefix(fileInfo) + new File(name).getName();
            List<String> lines = catalog.computeIfAbsent(name, k -> new ArrayList<>());
            readLines(fileInfo, lines);
            return false;
        }

        return true;
    }

    void readLines(final FileInfo fileInfo, final List<String> lines) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(fileInfo.getContents(), getEncoding()))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (!lines.contains(line)) {
                    lines.add(line);
                }
            }
        }
    }

    protected final Map<String, List<String>> getCatalog() {
        return catalog;
    }

    protected final void setCatalog(final Map<String, List<String>> catalog) {
        this.catalog = catalog;
    }
}
