package fr.polystack.users;

import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.operator.jcajce.JcaContentVerifierProviderBuilder;
import org.bouncycastle.pkcs.PKCS10CertificationRequest;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** La demande de certificat porte l'identité Kubernetes de l'utilisateur et est bien signée. */
class KubeconfigServiceTest {

    @Test
    void demandeDeCertificat() throws Exception {
        KeyPair keys = KubeconfigService.generateKeys();
        var request = new PKCS10CertificationRequest(KubeconfigService.csrDer("alice", keys));

        assertEquals("polystack:alice", request.getSubject().getRDNs(BCStyle.CN)[0].getFirst().getValue().toString());
        assertEquals("polystack:users", request.getSubject().getRDNs(BCStyle.O)[0].getFirst().getValue().toString());
        assertTrue(request.isSignatureValid(new JcaContentVerifierProviderBuilder().build(keys.getPublic())));
    }
}
