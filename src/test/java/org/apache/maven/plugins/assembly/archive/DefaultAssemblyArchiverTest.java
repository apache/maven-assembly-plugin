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
package org.apache.maven.plugins.assembly.archive;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.maven.model.Model;
import org.apache.maven.plugins.assembly.AssemblerConfigurationSource;
import org.apache.maven.plugins.assembly.InvalidAssemblerConfigurationException;
import org.apache.maven.plugins.assembly.archive.phase.AssemblyArchiverPhase;
import org.apache.maven.plugins.assembly.filter.ContainerDescriptorHandler;
import org.apache.maven.plugins.assembly.model.Assembly;
import org.apache.maven.plugins.assembly.model.ContainerDescriptorHandlerConfig;
import org.apache.maven.plugins.assembly.mojos.AbstractAssemblyMojo;
import org.apache.maven.plugins.assembly.testutils.PojoConfigSource;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.DefaultPlexusContainer;
import org.codehaus.plexus.PlexusContainer;
import org.codehaus.plexus.PlexusContainerException;
import org.codehaus.plexus.archiver.Archiver;
import org.codehaus.plexus.archiver.ArchiverException;
import org.codehaus.plexus.archiver.diags.NoOpArchiver;
import org.codehaus.plexus.archiver.manager.ArchiverManager;
import org.codehaus.plexus.archiver.manager.NoSuchArchiverException;
import org.codehaus.plexus.archiver.tar.TarArchiver;
import org.codehaus.plexus.archiver.tar.TarLongFileMode;
import org.codehaus.plexus.archiver.war.WarArchiver;
import org.codehaus.plexus.archiver.zip.ZipArchiver;
import org.codehaus.plexus.build.BuildContext;
import org.codehaus.plexus.component.configurator.BasicComponentConfigurator;
import org.codehaus.plexus.interpolation.fixed.FixedStringSearchInterpolator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@MockitoSettings(strictness = Strictness.WARN)
@ExtendWith(MockitoExtension.class)
public class DefaultAssemblyArchiverTest {
    @TempDir
    private File temporaryFolder;

    private ArchiverManager archiverManager;

    private PlexusContainer container;

    private BasicComponentConfigurator configurator;

    private BuildContext buildContext;

    public static void setupInterpolators(AssemblerConfigurationSource configSource) {
        when(configSource.getRepositoryInterpolator()).thenReturn(FixedStringSearchInterpolator.create());
        when(configSource.getCommandLinePropsInterpolator()).thenReturn(FixedStringSearchInterpolator.create());
        when(configSource.getEnvInterpolator()).thenReturn(FixedStringSearchInterpolator.create());
    }

    public static void setupInterpolators(AssemblerConfigurationSource configSource, MavenProject mavenProject) {
        when(configSource.getCommandLinePropsInterpolator()).thenReturn(FixedStringSearchInterpolator.create());
        when(configSource.getEnvInterpolator()).thenReturn(FixedStringSearchInterpolator.create());
        when(configSource.getMainProjectInterpolator())
                .thenReturn(AbstractAssemblyMojo.mainProjectInterpolator(mavenProject));
    }

    @BeforeEach
    void setup() throws PlexusContainerException {
        this.archiverManager = mock(ArchiverManager.class);
        this.container = new DefaultPlexusContainer();
        this.configurator = new BasicComponentConfigurator();
        this.buildContext = mock(BuildContext.class);
    }

    @Test
    void failWhenAssemblyIdIsNull() throws Exception {
        assertThrows(InvalidAssemblerConfigurationException.class, () -> {
            final DefaultAssemblyArchiver archiver = createSubject(Collections.emptyList());
            archiver.createArchive(new Assembly(), "full-name", "zip", null, null);
        });
    }

    @Test
    void createArchive() throws Exception {
        Archiver archiver = mock(Archiver.class);

        when(archiverManager.getArchiver("zip")).thenReturn(archiver);

        final AssemblyArchiverPhase phase = mock(AssemblyArchiverPhase.class);

        final File outDir = newFolder(temporaryFolder, "out");

        final AssemblerConfigurationSource configSource = mock(AssemblerConfigurationSource.class);
        when(configSource.getTemporaryRootDirectory()).thenReturn(new File(temporaryFolder, "temp"));
        when(configSource.getOverrideUid()).thenReturn(0);
        when(configSource.getOverrideUserName()).thenReturn("root");
        when(configSource.getOverrideGid()).thenReturn(0);
        when(configSource.getOverrideGroupName()).thenReturn("root");
        when(configSource.getOutputDirectory()).thenReturn(outDir);
        when(configSource.getFinalName()).thenReturn("finalName");
        when(configSource.getWorkingDirectory()).thenReturn(new File("."));

        final Assembly assembly = new Assembly();
        assembly.setId("id");

        final DefaultAssemblyArchiver subject = createSubject(Collections.singletonList(phase));

        subject.createArchive(assembly, "full-name", "zip", configSource, null);

        // result of easymock migration, should be assert of expected result instead of verifying methodcalls
        verify(configSource).getArchiverConfig();
        verify(configSource).getFinalName();
        verify(configSource).getOutputDirectory();
        verify(configSource, atLeastOnce()).getOverrideUid();
        verify(configSource, atLeastOnce()).getOverrideUserName();
        verify(configSource, atLeastOnce()).getOverrideGid();
        verify(configSource, atLeastOnce()).getOverrideGroupName();
        verify(configSource).getTemporaryRootDirectory();
        verify(configSource).getWorkingDirectory();
        verify(configSource).isDryRun();
        verify(configSource).isIgnoreDirFormatExtensions();
        verify(configSource).isIgnorePermissions();
        verify(configSource).isUpdateOnly();

        verify(phase).execute(eq(assembly), any(Archiver.class), eq(configSource));

        verify(archiver).createArchive();
        verify(archiver).setDestFile(new File(outDir, "full-name.zip"));
        verify(archiver, times(2)).setForced(true);
        verify(archiver).setIgnorePermissions(false);
        verify(archiver).setOverrideUid(0);
        verify(archiver).setOverrideUserName("root");
        verify(archiver).setOverrideGid(0);
        verify(archiver).setOverrideGroupName("root");

        verify(archiverManager).getArchiver("zip");
        verify(buildContext).refresh(new File(outDir, "full-name.zip"));
    }

    @Test
    void createArchiverShouldConfigureArchiver() throws Exception {
        final TestArchiverWithConfig archiver = new TestArchiverWithConfig();

        when(archiverManager.getArchiver("dummy")).thenReturn(archiver);

        final AssemblerConfigurationSource configSource = mock(AssemblerConfigurationSource.class);

        final String simpleConfig = "value";

        when(configSource.getArchiverConfig())
                .thenReturn("<configuration><simpleConfig>" + simpleConfig + "</simpleConfig></configuration>");

        final MavenProject project = new MavenProject(new Model());

        when(configSource.getProject()).thenReturn(project);
        when(configSource.getWorkingDirectory()).thenReturn(new File("."));

        when(configSource.isIgnorePermissions()).thenReturn(true);
        setupInterpolators(configSource);

        when(configSource.getOverrideUid()).thenReturn(0);
        when(configSource.getOverrideUserName()).thenReturn("root");
        when(configSource.getOverrideGid()).thenReturn(0);
        when(configSource.getOverrideGroupName()).thenReturn("root");

        final DefaultAssemblyArchiver subject = createSubject(new ArrayList<>());

        subject.createArchiver("dummy", false, "finalName", configSource, null, null);

        assertEquals(simpleConfig, archiver.getSimpleConfig());

        // result of easymock migration, should be assert of expected result instead of verifying methodcalls
        verify(archiverManager).getArchiver("dummy");
    }

    @Test
    void createArchiverShouldCreateTarArchiverWithNoCompression() throws Exception {
        final TestTarArchiver ttArchiver = new TestTarArchiver();

        when(archiverManager.getArchiver("tar")).thenReturn(ttArchiver);

        final AssemblerConfigurationSource configSource = mock(AssemblerConfigurationSource.class);
        when(configSource.getTarLongFileMode()).thenReturn(TarLongFileMode.fail.toString());
        when(configSource.getWorkingDirectory()).thenReturn(new File("."));
        when(configSource.isIgnorePermissions()).thenReturn(true);
        when(configSource.getOverrideUid()).thenReturn(0);
        when(configSource.getOverrideUserName()).thenReturn("root");
        when(configSource.getOverrideGid()).thenReturn(0);
        when(configSource.getOverrideGroupName()).thenReturn("root");

        final DefaultAssemblyArchiver subject = createSubject(new ArrayList<>());

        subject.createArchiver("tar", false, "finalName", configSource, null, null);

        assertNull(ttArchiver.compressionMethod);
        assertEquals(TarLongFileMode.fail, ttArchiver.longFileMode);

        // result of easymock migration, should be assert of expected result instead of verifying methodcalls
        verify(configSource).getArchiverConfig();
        verify(configSource, times(2)).getOverrideGid();
        verify(configSource, times(2)).getOverrideGroupName();
        verify(configSource, times(2)).getOverrideUid();
        verify(configSource, times(2)).getOverrideUserName();
        verify(configSource).getTarLongFileMode();
        verify(configSource).getWorkingDirectory();
        verify(configSource).isDryRun();
        verify(configSource).isIgnorePermissions();
        verify(configSource).isUpdateOnly();

        verify(archiverManager).getArchiver("tar");
    }

    @Test
    void createArchiverShouldCreateWarArchiverWitExpectWebXmlSetToFalse() throws Exception {
        final TestWarArchiver twArchiver = new TestWarArchiver();

        when(archiverManager.getArchiver("war")).thenReturn(twArchiver);

        final AssemblerConfigurationSource configSource = mock(AssemblerConfigurationSource.class);
        when(configSource.getOverrideGid()).thenReturn(0);
        when(configSource.getOverrideGroupName()).thenReturn("root");
        when(configSource.getOverrideUid()).thenReturn(0);
        when(configSource.getOverrideUserName()).thenReturn("root");
        when(configSource.getProject()).thenReturn(new MavenProject(new Model()));
        when(configSource.getWorkingDirectory()).thenReturn(new File("."));
        when(configSource.isIgnorePermissions()).thenReturn(true);
        when(configSource.isRecompressZippedFiles()).thenReturn(false);

        final DefaultAssemblyArchiver subject = createSubject(new ArrayList<>());

        subject.createArchiver("war", false, null, configSource, null, null);

        assertNotNull(twArchiver.expectWebXml);
        assertFalse(twArchiver.expectWebXml);

        // result of easymock migration, should be assert of expected result instead of verifying methodcalls
        verify(configSource).getArchiverConfig();
        verify(configSource).getJarArchiveConfiguration();
        verify(configSource).getMavenSession();
        verify(configSource, times(2)).getOverrideGid();
        verify(configSource, times(2)).getOverrideGroupName();
        verify(configSource, times(2)).getOverrideUid();
        verify(configSource, times(2)).getOverrideUserName();
        verify(configSource).getProject();
        verify(configSource).getWorkingDirectory();
        verify(configSource).isDryRun();
        verify(configSource).isIgnorePermissions();
        verify(configSource).isUpdateOnly();

        verify(archiverManager).getArchiver("war");
    }

    @Test
    void createArchiverShouldCreateZipArchiver() throws Exception {
        final ZipArchiver archiver = new ZipArchiver();

        when(archiverManager.getArchiver("zip")).thenReturn(archiver);

        final AssemblerConfigurationSource configSource = mock(AssemblerConfigurationSource.class);
        when(configSource.getOverrideGid()).thenReturn(0);
        when(configSource.getOverrideGroupName()).thenReturn("root");
        when(configSource.getOverrideUid()).thenReturn(0);
        when(configSource.getOverrideUserName()).thenReturn("root");
        when(configSource.getWorkingDirectory()).thenReturn(new File("."));
        when(configSource.isIgnorePermissions()).thenReturn(true);
        when(configSource.isRecompressZippedFiles()).thenReturn(false);

        final DefaultAssemblyArchiver subject = createSubject(new ArrayList<>());

        subject.createArchiver("zip", false, null, configSource, null, null);

        // result of easymock migration, should be assert of expected result instead of verifying methodcalls
        verify(configSource).getArchiverConfig();
        verify(configSource, times(2)).getOverrideGid();
        verify(configSource, times(2)).getOverrideGroupName();
        verify(configSource, times(2)).getOverrideUid();
        verify(configSource, times(2)).getOverrideUserName();
        verify(configSource).getWorkingDirectory();
        verify(configSource).isDryRun();
        verify(configSource).isIgnorePermissions();
        verify(configSource).isUpdateOnly();

        verify(archiverManager).getArchiver("zip");
    }

    @Test
    void createTarArchiverShouldNotInitializeCompression() throws Exception {
        final TestTarArchiver archiver = new TestTarArchiver();

        when(archiverManager.getArchiver("tar")).thenReturn(archiver);

        final DefaultAssemblyArchiver subject = createSubject(new ArrayList<>());

        PojoConfigSource configSource = new PojoConfigSource();
        configSource.setTarLongFileMode(TarLongFileMode.fail.name());
        configSource.setWorkingDirectory(new File(""));
        configSource.setRecompressZippedFiles(false);

        subject.createArchiver("tar", true, "", configSource, null, null);

        assertNull(new TestTarArchiver().compressionMethod);
        assertEquals(TarLongFileMode.fail, archiver.longFileMode);

        // result of easymock migration, should be assert of expected result instead of verifying methodcalls
        verify(archiverManager).getArchiver("tar");
    }

    @Test
    void createTarArchiverInvalidFormatShouldFailWithInvalidCompression() throws Exception {

        when(archiverManager.getArchiver("tar.ZZZ")).thenThrow(new NoSuchArchiverException("no archiver"));

        final DefaultAssemblyArchiver subject = createSubject(new ArrayList<>());

        try {
            subject.createArchiver("tar.ZZZ", true, "", null, null, null);

            fail("Invalid compression formats should throw an error.");
        } catch (final NoSuchArchiverException e) {
            // expected.
        }

        // result of easymock migration, should be assert of expected result instead of verifying methodcalls
        verify(archiverManager).getArchiver("tar.ZZZ");
    }

    @Test
    void assembliesUsingContainerDescriptorHandlersAreNotCreatedConcurrently() throws Exception {
        assertEquals(1, maxConcurrentAssemblies(true));
    }

    @Test
    void assembliesWithoutContainerDescriptorHandlersAreCreatedConcurrently() throws Exception {
        assertEquals(2, maxConcurrentAssemblies(false));
    }

    private int maxConcurrentAssemblies(boolean withHandler) throws Exception {
        when(archiverManager.getArchiver("zip")).thenAnswer(invocation -> mock(Archiver.class));

        final AssemblerConfigurationSource configSource = mock(AssemblerConfigurationSource.class);
        when(configSource.getTemporaryRootDirectory()).thenReturn(new File(temporaryFolder, "temp"));
        when(configSource.getOutputDirectory()).thenReturn(newFolder(temporaryFolder, "out"));
        when(configSource.getFinalName()).thenReturn("finalName");
        when(configSource.getWorkingDirectory()).thenReturn(new File("."));

        final AtomicInteger running = new AtomicInteger();
        final AtomicInteger maxRunning = new AtomicInteger();
        final CountDownLatch bothInside = new CountDownLatch(2);
        final AssemblyArchiverPhase phase = mock(AssemblyArchiverPhase.class);
        doAnswer(invocation -> {
                    maxRunning.accumulateAndGet(running.incrementAndGet(), Math::max);
                    bothInside.countDown();
                    // times out when the other assembly is not allowed in
                    bothInside.await(1, TimeUnit.SECONDS);
                    running.decrementAndGet();
                    return null;
                })
                .when(phase)
                .execute(any(), any(), any());

        final Assembly assembly = new Assembly();
        assembly.setId("id");
        if (withHandler) {
            final ContainerDescriptorHandlerConfig config = new ContainerDescriptorHandlerConfig();
            config.setHandlerName("handler");
            assembly.addContainerDescriptorHandler(config);
        }
        final DefaultAssemblyArchiver subject = new DefaultAssemblyArchiver(
                archiverManager,
                Collections.singletonList(phase),
                Collections.singletonMap("handler", mock(ContainerDescriptorHandler.class)),
                container,
                configurator,
                buildContext);

        final ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            final Callable<File> task = () -> subject.createArchive(assembly, "full-name", "zip", configSource, null);
            for (Future<File> future : executor.invokeAll(Arrays.asList(task, task))) {
                future.get();
            }
        } finally {
            executor.shutdown();
        }
        return maxRunning.get();
    }

    private DefaultAssemblyArchiver createSubject(final List<AssemblyArchiverPhase> phases) {
        return new DefaultAssemblyArchiver(
                archiverManager, phases, Collections.emptyMap(), container, configurator, buildContext);
    }

    private static final class TestTarArchiver extends TarArchiver {

        TarCompressionMethod compressionMethod;

        TarLongFileMode longFileMode;

        @Override
        protected void execute() throws ArchiverException, IOException {
            super.createArchive();
        }

        @Override
        public void setCompression(final TarCompressionMethod mode) {
            compressionMethod = mode;
            super.setCompression(mode);
        }

        @Override
        public void setLongfile(final TarLongFileMode mode) {
            longFileMode = mode;
            super.setLongfile(mode);
        }
    }

    private static final class TestWarArchiver extends WarArchiver {

        Boolean expectWebXml;

        @Override
        public void setExpectWebXml(boolean expectWebXml) {
            this.expectWebXml = expectWebXml;
            super.setExpectWebXml(expectWebXml);
        }
    }

    public static final class TestArchiverWithConfig extends NoOpArchiver {

        private String simpleConfig;

        public String getSimpleConfig() {
            return simpleConfig;
        }

        public String getDuplicateBehavior() {
            return Archiver.DUPLICATES_ADD;
        }
    }

    private static File newFolder(File root, String... subDirs) throws IOException {
        String subFolder = String.join("/", subDirs);
        File result = new File(root, subFolder);
        if (!result.mkdirs()) {
            throw new IOException("Couldn't create folders " + root);
        }
        return result;
    }
}
