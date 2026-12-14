# PolyStack

A lightweight "OpenStack" on Kubernetes: a **React** web console and a **Quarkus** API that
turn a cluster into a self-service private cloud. Each user launches virtual machines
(KubeVirt) in their own space, without writing YAML or using `kubectl`.

## Installation

On a bare Kubernetes cluster (a pod network and nothing else):

```sh
kubectl apply --server-side -f https://raw.githubusercontent.com/Catsuri33/polystack/main/deploy/install.yaml
```

- The console is at `http://<node IP>:30080`. It shows the installation progress (storage,
  KubeVirt, CDI, catalogue, admin account) until it is finished.
- Account `admin`, password:
  ```sh
  kubectl -n polystack get secret polystack-initial-admin -o jsonpath='{.data.password}' | base64 -d
  ```
- The command can be run again: it breaks and duplicates nothing.

## What PolyStack does (milestone 1)

| OpenStack | PolyStack |
|---|---|
| Keystone | The admin creates accounts; each one gets a namespace, a quota (VMs, pods, CPU, memory, storage, GPUs), permissions limited to that namespace and a network closed by default. Users download a kubeconfig in their name, with the same permissions as in the console. |
| Nova, Glance | Launch a VM from an image (Debian 13, Ubuntu 24.04) and a flavor (`pc.small`, `pc.medium`, `pc.large`), with an SSH key. Start, stop, restart and delete it. |
| Horizon | Status, address and node of every VM, updated in real time. Clear messages when a quota is exceeded. |

Roadmap: containers (Zun/Magnum), volumes (Cinder), security groups and floating IPs (Neutron),
admin view of nodes and live migration, VNC console and logs in the browser.

## Architecture

```
browser ──HTTP──> NodePort Service :30080 ──> polystack pod (Quarkus)
                                               ├─ React console (static files)
                                               ├─ REST API /api/**
                                               ├─ Bootstrap: installs dependencies at startup
                                               └─ Kubernetes client
                                                    ├─ as the polystack ServiceAccount (installation, admin)
                                                    └─ on behalf of the user (impersonation) for everything else
```

## Choices and rationale

The assignment only mandates Kubernetes, Quarkus or Spring, and React. Every other choice is
explained here.

### 1. One line: `kubectl apply` of a single manifest, the API installs the rest

`deploy/install.yaml` only holds the base: namespace, ServiceAccount, permissions, Deployment and
Service. At startup, the API runs a **Bootstrap** (`bootstrap/Bootstrap.java`) that applies the
manifests embedded in the image, in order: local-path, KubeVirt operator, wait for its CRD,
KubeVirt CR, CDI operator, CDI CR, wait until both are deployed, catalogue, session key, admin
account.

- **Why not a plain `kubectl apply` of everything?** The `KubeVirt` and `CDI` CRs are rejected
  until their CRDs are established. The command would have to be run again: a manual step, which
  is not allowed. The Bootstrap can wait.
- **Why not Helm, Kustomize, Ansible or a script?** They would be extra tools. `kubectl` is part
  of Kubernetes; the Bootstrap is Quarkus code.
- **Idempotence**: everything goes through *server-side apply* (field manager `polystack`).
  Secrets (admin account, session key) and images are only created if absent: running again does
  not change the password or re-import anything. On error, the Bootstrap retries every 15 s until
  it succeeds.
- **Pinned versions**: KubeVirt v1.10.0, CDI v1.67.0 and local-path v0.0.38 are embedded in the
  image. The installation is reproducible and does not depend on GitHub at install time.
- Pod readiness does not depend on the installation: otherwise the Service would not expose the
  pod and the progress page would never show. The installation status is in `GET /api/status`,
  and login answers 503 until the session key exists.

### 2. Exposure: NodePort Service 30080

The node has an address on the school network: a NodePort makes the console reachable there
**without installing anything**. An Ingress would need a controller (nginx, Traefik); a
LoadBalancer would need MetalLB or Cilium LB-IPAM configuration. The choice will be revisited in
the "floating IP" milestone.

### 3. One image: Quarkus also serves the React console (Quinoa)

The console is a Vite project (`src/main/webui`) built during the Maven build and served by
Quarkus. One image, one origin (no CORS, simple session cookie), one Deployment to scale. Front-end
dependencies: `react` and `react-dom` only; tab navigation needs no router.

### 4. Quarkus rather than Spring

- `quarkus-kubernetes-client` (Fabric8) handles watches, server-side apply, impersonation and
  generic resources, and Quarkus provides a fake apiserver for tests.
- Fast startup and small memory footprint: it matters on a node that also runs the VMs.
- `quarkus-container-image-jib` builds and pushes the image **without Docker**.

### 5. KubeVirt resources as generic objects

KubeVirt has no official Java client. PolyStack handles `GenericKubernetesResource` objects with
explicit definitions (`k8s/KubeVirt.java`) and builds VMs in `vms/VmSpecBuilder.java`. That is
lighter than generating classes from 11,000 lines of CRDs for a few fields.

### 6. Kubernetes is the only source of truth, no database

| Data | Where it lives |
|---|---|
| Account | Secret `account-<name>` in `polystack`: **bcrypt** hash, role as a label |
| Space | Namespace `pc-<name>`, labelled `polystack.io/user` |
| Quota | ResourceQuota `polystack-quota` + LimitRange in `pc-<name>` |
| Permissions | RoleBinding to the `polystack-user` ClusterRole |
| Flavors | `VirtualMachineClusterInstancetype` (KubeVirt) |
| Images | `DataSource` + `DataVolume` in `polystack-images` (CDI) |
| VMs | `VirtualMachine` / `VirtualMachineInstance` |
| Session key | Secret `polystack-session-key` |

- The API **reads Kubernetes again on every request** and keeps no copy of the data.
- **Sessions = RS256 JWT** in an `HttpOnly`, `SameSite=Strict` cookie. The key lives in a Secret
  shared by all replicas: the API can be restarted or run as several copies, a session stays valid
  and every copy shows the same thing.
- **No database**: the only technical data (hashes, key) fits in Secrets. Without a database there
  is no StatefulSet or volume to manage, and the installation stays simple.

### 7. Permissions enforced by Kubernetes: impersonation and client certificates

- A user has a Kubernetes identity: `polystack:<name>`, group `polystack:users`.
- For every user action, the API talks to Kubernetes **on their behalf** (`Impersonate-User` /
  `Impersonate-Group` headers, `k8s/Clients.java`). The apiserver allows or denies: a forged
  request to another user's namespace is denied by RBAC, not by Java code.
- **Kubeconfig**: the API generates a key, sends a `CertificateSigningRequest` (signer
  `kubernetes.io/kube-apiserver-client`, CN `polystack:<name>`, O `polystack:users`, 30 days),
  approves it and returns a kubeconfig. Same identity as the console, hence **exactly the same
  permissions**. The private key is never stored.
- The `polystack-user` ClusterRole is bound **only** in `pc-<name>`: VMs, instances, disks, pods,
  deployments, services, NetworkPolicies; read-only quota; **no write access** to
  `ResourceQuota`, `LimitRange`, `Role`, `RoleBinding`: users cannot change their quota or
  permissions.
- The `polystack:users` group can read flavors and clone the images of `polystack-images`.
  When KubeVirt creates a VM disk, CDI checks the clone permission of the VM's ServiceAccount
  rather than the user's, so each user also gets a RoleBinding in `polystack-images` for the
  ServiceAccounts of their own namespace (`system:serviceaccounts:pc-<name>`), removed with the user.
- The `polystack` ServiceAccount is cluster-admin: it installs operators (CRDs, webhooks), creates
  namespaces, approves certificates, and the administrator sees everything. It is the only
  privileged component, and it only acts in its own name for installation and administration.

### 8. Network isolation: NetworkPolicies, enforced by Cilium

In every `pc-<name>`, the `polystack-default-deny` NetworkPolicy blocks all incoming traffic
except from the same namespace. KubeVirt VMs (`masquerade` interface) go through their
`virt-launcher` pod, so the rule applies to them too. The only exception, `polystack-allow-cdi`:
copying an image arrives over the network from `polystack-images`. The cluster's pod network
(Cilium) enforces NetworkPolicies: nothing to install. With a pod network that does not enforce
them (Flannel alone), isolation would not be guaranteed.

### 9. Storage: local-path-provisioner

Single node, no distributed storage: a dynamic StorageClass on the local disk is the minimum CDI
needs. Ceph or Longhorn would be oversized. Accepted limitation: no live migration with local
volumes (and it needs two nodes): to be revisited in the admin milestone.

### 10. Native KubeVirt images and flavors

- **Images**: Debian 13 and Ubuntu 24.04, imported once by CDI into `polystack-images` (annotation
  `storage.bind.immediate.requested`, since local-path waits for a consumer), exposed as
  `DataSource`s. Each VM **clones** the image into its namespace (10 Gi disk).
- **Flavors**: `VirtualMachineClusterInstancetype` `pc.small` (1 vCPU, 1 Gi), `pc.medium` (2, 2 Gi),
  `pc.large` (2, 4 Gi), sized for the current node. The admin defines them, users can only read them.
- **SSH key** injected by cloud-init for the image's default user, after validation (one line,
  known format) and escaping: nothing else can be smuggled in.

### 11. Quota: enforced by Kubernetes, explained by PolyStack

The `ResourceQuota` (`count/virtualmachines.kubevirt.io`, `pods`, `requests.cpu`,
`requests.memory`, `requests.storage`, `requests.nvidia.com/gpu`) is the real limit. But a
rejected VM pod only shows up later, in an event: the API therefore checks **before** creating
the VM and answers, for example, "Not enough memory quota: flavor pc.medium requests 2Gi (+ 300Mi
to run the VM), 1Gi left." The LimitRange gives default requests to pods that have none, without a
default limit (it would also apply to VMs).

### 12. Real time: Server-Sent Events and Kubernetes watches

`GET /api/vms/events` opens, on behalf of the user, a watch on their VMs and instances, and sends
the full list on every change (and every 30 s to resynchronise). SSE rather than WebSocket: the
stream only goes from server to browser, and `EventSource` reconnects by itself. The console
always shows the real state of the cluster.

### 13. Start, stop, restart

Starting and stopping change `spec.runStrategy` (`Always` / `Halted`); restarting deletes the
instance, which the VM recreates right away. Everything goes through the standard Kubernetes API,
without the `subresources.kubevirt.io` aggregated API.

## Known limitations

- Console over HTTP: the session cookie is not marked `Secure`.
- A downloaded kubeconfig cannot be revoked before it expires (30 days), a limitation of the
  CertificateSigningRequest API. Deleting the user does remove their permissions.
- A VM's address is internal to the cluster: until floating IPs, SSH access goes through
  `virtctl ssh` with the kubeconfig.
- Single node: no live migration.

## Development

From `SysAdmin/`, `nix develop ./nix` provides Java 21, Maven, Node and kubectl.

```sh
./mvnw quarkus:dev        # API on :8080, React console (Vite) served at the same place
./mvnw package            # tests + build of the API and the console
```

In dev, the Bootstrap is disabled (`-Dpolystack.bootstrap.enabled=true` enables it against the
`$KUBECONFIG` cluster). Tests run against a fake apiserver (Fabric8 mock server).

| Folder | Contents |
|---|---|
| `src/main/java/fr/polystack/bootstrap/` | installation at startup, admin account |
| `src/main/java/fr/polystack/auth/` | accounts, sessions, login |
| `src/main/java/fr/polystack/users/` | user provisioning, quota, kubeconfig |
| `src/main/java/fr/polystack/vms/`, `catalog/` | VMs, images, flavors |
| `src/main/java/fr/polystack/k8s/` | clients (admin, impersonation), apply, KubeVirt resources |
| `src/main/resources/bootstrap/` | manifests installed by the API (pinned versions) |
| `src/main/webui/` | React console |
| `deploy/install.yaml` | the only thing you apply |

## CI/CD and releases

GitHub Actions (`.github/workflows/ci.yml`) builds and tests every pull request and push. Images
are built and pushed by Jib (no Docker) with the workflow's own `GITHUB_TOKEN`: no personal token.

| Event | Image pushed to `ghcr.io/catsuri33/polystack` |
|---|---|
| Pull request | none (tests and build only) |
| Push to `main` | `sha-<commit>` and `latest` |
| Tag `vX.Y.Z` | `X.Y.Z`, the tag `deploy/install.yaml` deploys |

To release a version:

1. Set the same version in `pom.xml` (`<version>`) and `deploy/install.yaml` (image tag).
2. Commit, push, then tag:
   ```sh
   git tag vX.Y.Z && git push origin vX.Y.Z
   ```
   The workflow refuses the release if the tag, `pom.xml` and `install.yaml` disagree.
3. Once the workflow is green, re-run the install line: the cluster rolls out the new version.

The package must be public (Package settings → Change visibility) so the cluster can pull it
without a secret, and the repository must have write access to it (Package settings →
Manage Actions access → `polystack`: Write).
