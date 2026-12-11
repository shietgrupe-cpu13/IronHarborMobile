package org.vera20k;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import java.nio.file.Files;
import static org.junit.Assert.*;

public class DirectGameStorageTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    private File archive(File root, String name) throws Exception {
        return Files.write(new File(root, name).toPath(), new byte[] {1, 2, 3}).toFile();
    }

    @Test public void baseRa2IsAcceptedInPlace() throws Exception {
        File game = temp.newFolder("game");
        File mix = archive(game, "Ra2.MiX");
        byte[] before = Files.readAllBytes(mix.toPath());
        assertEquals(game.getCanonicalFile(), DirectGameStorage.find(game));
        assertArrayEquals(before, Files.readAllBytes(mix.toPath()));
        assertArrayEquals(new String[] {"Ra2.MiX"}, game.list());
        assertEquals(1, temp.getRoot().list().length); // no staging/copy/config in GameRoot
    }

    @Test public void yrRequiresBothReadableArchives() throws Exception {
        File game = temp.newFolder();
        archive(game, "RA2MD.MIX");
        assertFalse(DirectGameStorage.valid(game));
        archive(game, "RA2.MIX");
        assertTrue(DirectGameStorage.valid(game));
    }

    @Test public void emptyArchiveIsNotAccepted() throws Exception {
        File game = temp.newFolder();
        assertTrue(new File(game, "ra2.mix").createNewFile());
        assertNull(DirectGameStorage.find(game));
    }

    @Test public void unreadableYrIsNotMistakenForBaseRa2() throws Exception {
        File game = temp.newFolder();
        archive(game, "ra2.mix");
        assertTrue(new File(game, "ra2md.mix").mkdir());
        assertFalse(DirectGameStorage.valid(game));
    }

    @Test public void archiveMustActuallyOpenNotJustReportReadable() {
        File fake = new File(temp.getRoot(), "missing.mix") {
            @Override public boolean isFile() { return true; }
            @Override public boolean canRead() { return true; }
        };
        assertFalse(DirectGameStorage.readableArchive(fake));
    }

    @Test public void nestedSelectionReturnsArchiveDirectoryNotWrapper() throws Exception {
        File wrapper = temp.newFolder("wrapper");
        File game = new File(wrapper, "retail/disc/game");
        assertTrue(game.mkdirs());
        archive(game, "ra2.mix");
        assertEquals(game.getCanonicalFile(), DirectGameStorage.find(wrapper));
    }

    @Test public void badSiblingDoesNotHideValidInstallation() throws Exception {
        File wrapper = temp.newFolder();
        File bad = new File(wrapper, "a-broken");
        assertTrue(bad.mkdir());
        archive(bad, "ra2md.mix");
        File good = new File(wrapper, "b-game");
        assertTrue(good.mkdir());
        archive(good, "ra2.mix");
        assertEquals(good.getCanonicalFile(), DirectGameStorage.find(wrapper));
    }

    @Test public void searchIsDepthBounded() throws Exception {
        File wrapper = temp.newFolder();
        File deep = new File(wrapper, "a/b/c/d/e");
        assertTrue(deep.mkdirs());
        archive(deep, "ra2.mix");
        assertNull(DirectGameStorage.find(wrapper));
    }

    @Test public void revokedOrMissingPathIsRejected() {
        assertNull(DirectGameStorage.find(new File(temp.getRoot(), "gone")));
    }

    @Test public void permissionDependsOnApiAndActualAccess() {
        for (int sdk : new int[] {26, 28, 29, 30, 33, 36}) {
            assertEquals(DirectGameStorage.Permission.NONE, DirectGameStorage.permission(sdk, true, false));
            assertEquals(DirectGameStorage.Permission.NONE, DirectGameStorage.permission(sdk, false, true));
            assertEquals(sdk < 30 ? DirectGameStorage.Permission.LEGACY_READ :
                DirectGameStorage.Permission.ALL_FILES_SETTINGS, DirectGameStorage.permission(sdk, false, false));
        }
    }

    @Test public void documentIdsResolvePrimaryAndRemovableVolumes() throws Exception {
        File primary = temp.newFolder("primary");
        File volumes = temp.newFolder("storage");
        assertEquals(new File(primary, "Games/RA2").getCanonicalFile(),
            DirectGameStorage.documentPath("primary:Games/RA2", primary, volumes));
        assertEquals(new File(volumes, "1234-ABCD/RA2").getCanonicalFile(),
            DirectGameStorage.documentPath("1234-ABCD:RA2", primary, volumes));
    }

    @Test public void malformedAndEscapingDocumentIdsAreRejected() throws Exception {
        File primary = temp.newFolder("primary");
        File volumes = temp.newFolder("storage");
        for (String id : new String[] {"primary:../../escape", "../escape:RA2", "raw", ":RA2"}) {
            assertNull(id, DirectGameStorage.documentPath(id, primary, volumes));
        }
    }
}
