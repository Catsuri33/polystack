package fr.polystack.vms;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VmSpecBuilderTest {

    @Test
    void laCleEstEchappeeDansCloudInit() {
        assertEquals("\"a\\\"b\\\\c\\u000ad\"", VmSpecBuilder.jsonString("a\"b\\c\nd"));
        String userData = VmSpecBuilder.userData("ssh-ed25519 AAAA x\"y");
        assertTrue(userData.startsWith("#cloud-config\nssh_authorized_keys:\n  - \"ssh-ed25519 AAAA x\\\"y\"\n"), userData);
    }

    @Test
    void formatDeCleSsh() {
        assertTrue(VmService.SSH_KEY.matcher("ssh-ed25519 AAAAC3Nza alice@laptop").matches());
        assertTrue(VmService.SSH_KEY.matcher("ecdsa-sha2-nistp256 AAAAE2Vj==").matches());
        assertFalse(VmService.SSH_KEY.matcher("ssh-ed25519 AAAA\nruncmd: x").matches());
        assertFalse(VmService.SSH_KEY.matcher("-----BEGIN OPENSSH PRIVATE KEY-----").matches());
    }
}
