package fr.polycloud.users;

import fr.polycloud.k8s.Identity;
import io.fabric8.kubernetes.api.model.ConfigMap;
import io.fabric8.kubernetes.api.model.Node;
import io.fabric8.kubernetes.api.model.NodeAddress;
import io.fabric8.kubernetes.api.model.certificates.v1.CertificateSigningRequest;
import io.fabric8.kubernetes.api.model.certificates.v1.CertificateSigningRequestBuilder;
import io.fabric8.kubernetes.api.model.certificates.v1.CertificateSigningRequestConditionBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.bouncycastle.asn1.x500.X500NameBuilder;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.pkcs.PKCS10CertificationRequest;
import org.bouncycastle.pkcs.PKCS10CertificationRequestBuilder;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Fabrique le kubeconfig d'un utilisateur : un certificat client signé par le cluster
 * (API CertificateSigningRequest), au nom polycloud:&lt;nom&gt; du groupe polycloud:users.
 * C'est l'identité qu'utilise la console en impersonation : mêmes droits RBAC.
 *
 * <p>La clé privée est générée ici et n'est jamais stockée : elle n'existe que dans le fichier téléchargé.
 */
@ApplicationScoped
public class KubeconfigService {

    static final String SIGNER = "kubernetes.io/kube-apiserver-client";
    static final Duration VALIDITY = Duration.ofDays(30);

    @Inject
    KubernetesClient client;

    @ConfigProperty(name = "polycloud.namespace")
    String namespace;

    /** URL de l'apiserver vue de l'extérieur. Par défaut : IP du premier nœud control-plane, port 6443. */
    @ConfigProperty(name = "polycloud.kubeconfig.server")
    Optional<String> server;

    public String kubeconfig(String username) {
        KeyPair keys = generateKeys();
        String csrName = "polycloud-" + username + "-" + System.currentTimeMillis();
        CertificateSigningRequest csr = new CertificateSigningRequestBuilder()
                .withNewMetadata().withName(csrName).addToLabels(Identity.LABEL_PART_OF, "polycloud").endMetadata()
                .withNewSpec()
                .withRequest(base64(pem("CERTIFICATE REQUEST", csrDer(username, keys))))
                .withSignerName(SIGNER)
                .withUsages("client auth")
                .withExpirationSeconds((int) VALIDITY.toSeconds())
                .endSpec()
                .build();

        var resource = client.certificates().v1().certificateSigningRequests().withName(csrName);
        client.certificates().v1().certificateSigningRequests().resource(csr).create();
        try {
            resource.approve(new CertificateSigningRequestConditionBuilder()
                    .withType("Approved").withStatus("True")
                    .withReason("PolyCloudApproved").withMessage("Kubeconfig téléchargé depuis la console PolyCloud")
                    .build());
            CertificateSigningRequest signed = resource.waitUntilCondition(
                    c -> c != null && c.getStatus() != null && c.getStatus().getCertificate() != null
                            && !c.getStatus().getCertificate().isEmpty(),
                    30, TimeUnit.SECONDS);
            // status.certificate est déjà le PEM encodé en base64, comme l'attend un kubeconfig.
            return render(username, signed.getStatus().getCertificate(), base64(pem("PRIVATE KEY", keys.getPrivate().getEncoded())));
        } finally {
            resource.delete();
        }
    }

    static byte[] csrDer(String username, KeyPair keys) {
        var subject = new X500NameBuilder(BCStyle.INSTANCE)
                .addRDN(BCStyle.O, Identity.GROUP)
                .addRDN(BCStyle.CN, Identity.kubernetesUser(username))
                .build();
        try {
            PKCS10CertificationRequest request = new PKCS10CertificationRequestBuilder(
                    subject, SubjectPublicKeyInfo.getInstance(keys.getPublic().getEncoded()))
                    .build(new JcaContentSignerBuilder("SHA256withECDSA").build(keys.getPrivate()));
            return request.getEncoded();
        } catch (OperatorCreationException e) {
            throw new IllegalStateException(e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static KeyPair generateKeys() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            return generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private String render(String username, String certificateData, String keyData) {
        String ns = Identity.namespace(username);
        String user = Identity.kubernetesUser(username);
        return """
                apiVersion: v1
                kind: Config
                clusters:
                  - name: polycloud
                    cluster:
                      server: %s
                      certificate-authority-data: %s
                users:
                  - name: %s
                    user:
                      client-certificate-data: %s
                      client-key-data: %s
                contexts:
                  - name: polycloud
                    context:
                      cluster: polycloud
                      user: %s
                      namespace: %s
                current-context: polycloud
                """.formatted(serverUrl(), clusterCa(), user, certificateData, keyData, user, ns);
    }

    /** CA du cluster, publiée par Kubernetes dans chaque namespace. */
    private String clusterCa() {
        ConfigMap ca = client.configMaps().inNamespace(namespace).withName("kube-root-ca.crt").get();
        if (ca == null || ca.getData() == null || !ca.getData().containsKey("ca.crt")) {
            throw new IllegalStateException("ConfigMap kube-root-ca.crt introuvable");
        }
        return base64(ca.getData().get("ca.crt").getBytes(StandardCharsets.UTF_8));
    }

    private String serverUrl() {
        return server.orElseGet(() -> client.nodes().withLabel("node-role.kubernetes.io/control-plane").list().getItems().stream()
                .map(Node::getStatus)
                .flatMap(s -> s.getAddresses().stream())
                .filter(a -> "InternalIP".equals(a.getType()))
                .map(NodeAddress::getAddress)
                .findFirst()
                .map(ip -> "https://" + (ip.contains(":") ? "[" + ip + "]" : ip) + ":6443")
                .orElseThrow(() -> new IllegalStateException("Aucun nœud control-plane trouvé")));
    }

    static byte[] pem(String type, byte[] der) {
        String body = Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(der);
        return ("-----BEGIN " + type + "-----\n" + body + "\n-----END " + type + "-----\n").getBytes(StandardCharsets.US_ASCII);
    }

    private static String base64(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }
}
