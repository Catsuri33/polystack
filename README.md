# PolyStack

Un « OpenStack » léger sur Kubernetes : une console web **React** et une API **Quarkus**
qui transforment un cluster en cloud privé en libre-service. Chaque utilisateur lance ses
machines virtuelles (KubeVirt) dans son propre espace, sans écrire de YAML ni utiliser `kubectl`.

## Installation

Sur un cluster Kubernetes nu (réseau de pods et rien d'autre) :

```sh
kubectl apply --server-side -f https://raw.githubusercontent.com/Catsuri33/polystack/main/deploy/install.yaml
```

- La console est sur `http://<IP d'un nœud>:30080`. Elle affiche l'avancement de l'installation
  (stockage, KubeVirt, CDI, catalogue, compte admin) jusqu'à ce qu'elle soit finie.
- Compte `admin`, mot de passe :
  ```sh
  kubectl -n polystack get secret polystack-initial-admin -o jsonpath='{.data.password}' | base64 -d
  ```
- La commande peut être relancée : elle ne casse et ne duplique rien.

## Ce que PolyStack permet (jalon 1)

| OpenStack | PolyStack |
|---|---|
| Keystone | L'admin crée des comptes ; chacun reçoit un namespace, un quota (VM, pods, CPU, mémoire, stockage, GPU), des droits limités à ce namespace et un réseau fermé par défaut. L'utilisateur télécharge un kubeconfig à son nom, avec les mêmes droits que dans la console. |
| Nova, Glance | Lancer une VM à partir d'une image (Debian 13, Ubuntu 24.04) et d'un gabarit (`pc.small`, `pc.medium`, `pc.large`), avec une clé SSH. La démarrer, l'arrêter, la redémarrer, la supprimer. |
| Horizon | État, adresse et nœud de chaque VM, mis à jour en temps réel. Messages clairs en cas de dépassement de quota. |

Feuille de route : conteneurs (Zun/Magnum), volumes (Cinder), groupes de sécurité et IP flottante
(Neutron), vue admin des nœuds et migration à chaud, console VNC et journaux dans le navigateur.

## Architecture

```
navigateur ──HTTP──> Service NodePort :30080 ──> Pod polystack (Quarkus)
                                                  ├─ console React (fichiers statiques)
                                                  ├─ API REST /api/**
                                                  ├─ Bootstrap : installe les dépendances au démarrage
                                                  └─ client Kubernetes
                                                       ├─ en tant que ServiceAccount polystack (installation, admin)
                                                       └─ au nom de l'utilisateur (impersonation) pour tout le reste
```

## Choix et justifications

Le sujet n'impose que Kubernetes, Quarkus ou Spring, et React. Chaque autre choix est justifié ici.

### 1. Une ligne : `kubectl apply` d'un seul manifeste, l'API installe le reste

`deploy/install.yaml` ne contient que le socle : namespace, ServiceAccount, droits, Deployment et
Service. Au démarrage, l'API exécute un **Bootstrap** (`bootstrap/Bootstrap.java`) qui applique dans
l'ordre les manifestes embarqués dans l'image : local-path, opérateur KubeVirt, attente de son CRD,
CR KubeVirt, opérateur CDI, CR CDI, attente que les deux soient déployés, catalogue, clé de session,
compte admin.

- **Pourquoi pas un simple `kubectl apply` de tout ?** Les CR `KubeVirt` et `CDI` sont refusées
  tant que leurs CRD ne sont pas établies. Il faudrait relancer la commande : c'est une action
  manuelle, interdite. Le Bootstrap, lui, sait attendre.
- **Pourquoi pas Helm, Kustomize, Ansible ou un script ?** Ce seraient des outils en plus.
  `kubectl` fait partie de Kubernetes ; le Bootstrap est du Quarkus.
- **Idempotence** : tout passe par du *server-side apply* (field manager `polystack`). Les Secrets
  (compte admin, clé de session) et les images ne sont créés que s'ils sont absents : relancer ne
  change pas le mot de passe et ne réimporte rien. En cas d'erreur, le Bootstrap recommence
  toutes les 15 s jusqu'à réussir.
- **Versions figées** : KubeVirt v1.10.0, CDI v1.67.0 et local-path v0.0.38 sont embarqués dans
  l'image. L'installation est reproductible et ne dépend pas de GitHub au moment de l'installer.
- La readiness du pod ne dépend pas de l'installation : sinon le Service ne l'exposerait pas et la
  page d'avancement serait invisible. L'état de l'installation est dans `GET /api/status`, et la
  connexion répond 503 tant que la clé de session n'existe pas.

### 2. Exposition : Service NodePort 30080

Le nœud a une adresse du réseau de l'école : un NodePort y rend la console joignable **sans rien
installer**. Un Ingress demanderait un contrôleur (nginx, Traefik), un LoadBalancer demanderait
MetalLB ou la configuration LB-IPAM de Cilium. Le choix sera revu au jalon « IP flottante ».

### 3. Une seule image : Quarkus sert aussi la console React (Quinoa)

La console est un projet Vite (`src/main/webui`) compilé pendant le build Maven et servi par
Quarkus. Une seule image, une seule origine (pas de CORS, cookie de session simple), un seul
Deployment à multiplier. Dépendances front : `react` et `react-dom` seulement ; la navigation par
onglets n'a pas besoin de routeur.

### 4. Quarkus plutôt que Spring

- `quarkus-kubernetes-client` (Fabric8) gère watch, server-side apply, impersonation et ressources
  génériques, et Quarkus fournit un faux apiserver pour les tests.
- Démarrage rapide et faible empreinte mémoire : sur un nœud qui fait aussi tourner les VM, ça compte.
- `quarkus-container-image-jib` construit et pousse l'image **sans Docker**.

### 5. Ressources KubeVirt en objets génériques

KubeVirt n'a pas de client Java officiel. PolyStack manipule des `GenericKubernetesResource` avec
des définitions explicites (`k8s/KubeVirt.java`) et construit les VM dans `vms/VmSpecBuilder.java`.
C'est plus léger que générer des classes depuis 11 000 lignes de CRD pour quelques champs.

### 6. Kubernetes est la seule source de vérité, sans base de données

| Donnée | Où elle vit |
|---|---|
| Compte | Secret `account-<nom>` dans `polystack` : hash **bcrypt**, rôle en label |
| Espace | Namespace `pc-<nom>`, étiqueté `polystack.io/user` |
| Quota | ResourceQuota `polystack-quota` + LimitRange dans `pc-<nom>` |
| Droits | RoleBinding vers le ClusterRole `polystack-user` |
| Gabarits | `VirtualMachineClusterInstancetype` (KubeVirt) |
| Images | `DataSource` + `DataVolume` dans `polystack-images` (CDI) |
| VM | `VirtualMachine` / `VirtualMachineInstance` |
| Clé de session | Secret `polystack-session-key` |

- L'API **relit Kubernetes à chaque requête** et ne garde aucune copie des données.
- **Sessions = JWT RS256** dans un cookie `HttpOnly`, `SameSite=Strict`. La clé vit dans un Secret
  commun à tous les réplicas : on peut redémarrer l'API ou en lancer plusieurs copies, une session
  reste valide et toutes affichent la même chose.
- **Pas de base de données** : les seules données techniques (hash, clé) tiennent dans des
  Secrets. Sans base, pas de StatefulSet ni de volume à gérer, et l'installation reste simple.

### 7. Droits appliqués par Kubernetes : impersonation et certificat client

- Un utilisateur a une identité Kubernetes : `polystack:<nom>`, groupe `polystack:users`.
- Pour toute action de l'utilisateur, l'API parle à Kubernetes **en son nom** (en-têtes
  `Impersonate-User`/`Impersonate-Group`, `k8s/Clients.java`). C'est l'apiserver qui autorise ou
  refuse : une requête forgée vers le namespace d'un autre est refusée par RBAC, pas par du code Java.
- **Kubeconfig** : l'API génère une clé, envoie une `CertificateSigningRequest` (signer
  `kubernetes.io/kube-apiserver-client`, CN `polystack:<nom>`, O `polystack:users`, 30 jours),
  l'approuve et renvoie un kubeconfig. Même identité que la console, donc **exactement les mêmes
  droits**. La clé privée n'est jamais stockée.
- ClusterRole `polystack-user`, lié **seulement** dans `pc-<nom>` : VM, instances, disques, pods,
  déploiements, services, NetworkPolicy ; lecture seule du quota ; **aucune écriture** sur
  `ResourceQuota`, `LimitRange`, `Role`, `RoleBinding` : impossible de changer son quota ou ses droits.
- Le groupe `polystack:users` peut lire les gabarits et cloner les images de `polystack-images`.
- Le ServiceAccount `polystack` est cluster-admin : il installe des opérateurs (CRD, webhooks),
  crée les namespaces, approuve les certificats, et l'administrateur voit tout. C'est le seul
  composant privilégié, et il n'agit en son nom propre que pour l'installation et l'administration.

### 8. Isolation réseau : NetworkPolicy, appliquées par Cilium

Dans chaque `pc-<nom>`, la NetworkPolicy `polystack-default-deny` refuse tout trafic entrant sauf
celui du même namespace. Les VM KubeVirt (interface `masquerade`) passent par leur pod
`virt-launcher` : la règle s'applique aussi à elles. Seule exception, `polystack-allow-cdi` : la
copie d'une image arrive par le réseau depuis `polystack-images`. Le réseau de pods du cluster
(Cilium) applique les NetworkPolicy : rien à installer. Avec un réseau de pods qui ne les applique
pas (Flannel seul), l'isolation ne serait pas garantie.

### 9. Stockage : local-path-provisioner

Un seul nœud, pas de stockage distribué : une StorageClass dynamique sur le disque local est le
minimum dont CDI a besoin. Ceph ou Longhorn seraient surdimensionnés. Limite assumée : pas de
migration à chaud avec des volumes locaux (et il faut deux nœuds) : à revoir au jalon admin.

### 10. Images et gabarits natifs KubeVirt

- **Images** : Debian 13 et Ubuntu 24.04, importées une fois par CDI dans `polystack-images`
  (annotation `storage.bind.immediate.requested`, car local-path attend un consommateur), exposées
  par des `DataSource`. Chaque VM **clone** l'image dans son namespace (disque de 10 Gi).
- **Gabarits** : `VirtualMachineClusterInstancetype` `pc.small` (1 vCPU, 1 Gi), `pc.medium` (2, 2 Gi),
  `pc.large` (2, 4 Gi), dimensionnés pour le nœud actuel. L'admin les définit, les utilisateurs ne
  peuvent que les lire.
- **Clé SSH** injectée par cloud-init pour l'utilisateur par défaut de l'image, après validation
  (une ligne, format reconnu) et échappement : impossible d'y glisser d'autres instructions.

### 11. Quota : appliqué par Kubernetes, expliqué par PolyStack

Le `ResourceQuota` (`count/virtualmachines.kubevirt.io`, `pods`, `requests.cpu`, `requests.memory`,
`requests.storage`, `requests.nvidia.com/gpu`) est la vraie limite. Mais le refus du pod d'une VM
arrive après coup, dans un événement : l'API vérifie donc **avant** de créer la VM et répond par
exemple « Quota mémoire insuffisant : le gabarit pc.medium demande 2Gi (+ 300Mi pour faire tourner
la VM), il reste 1Gi ». Le LimitRange donne des requests par défaut aux pods qui n'en ont pas, sans
limite par défaut (elle s'appliquerait aussi aux VM).

### 12. Temps réel : Server-Sent Events et watch Kubernetes

`GET /api/vms/events` ouvre, au nom de l'utilisateur, un watch sur ses VM et leurs instances, et
renvoie la liste complète à chaque changement (plus toutes les 30 s pour resynchroniser). SSE
plutôt que WebSocket : le flux ne va que du serveur au navigateur, et `EventSource` se reconnecte
seul. La console montre toujours l'état réel du cluster.

### 13. Démarrer, arrêter, redémarrer

Démarrer et arrêter modifient `spec.runStrategy` (`Always` / `Halted`) ; redémarrer supprime
l'instance, que la VM recrée aussitôt. Tout passe par l'API Kubernetes standard, sans l'API
d'agrégation `subresources.kubevirt.io`.

## Limites connues

- Console en HTTP : le cookie de session n'est pas marqué `Secure`.
- Un kubeconfig téléchargé ne peut pas être révoqué avant son expiration (30 jours), limite de
  l'API CertificateSigningRequest. Supprimer l'utilisateur supprime en revanche ses droits.
- L'adresse d'une VM est interne au cluster : en attendant l'IP flottante, l'accès SSH passe par
  `virtctl ssh` avec le kubeconfig.
- Un seul nœud : pas de migration à chaud.

## Développement

Depuis `SysAdmin/`, `nix develop ./nix` fournit Java 21, Maven, Node et kubectl.

```sh
./mvnw quarkus:dev        # API sur :8080, console React (Vite) servie au même endroit
./mvnw package            # tests + construction de l'API et de la console
```

En dev, le Bootstrap est désactivé (`-Dpolystack.bootstrap.enabled=true` pour l'activer contre
le cluster de `$KUBECONFIG`). Les tests tournent contre un faux apiserver (mock server Fabric8).

| Dossier | Contenu |
|---|---|
| `src/main/java/fr/polystack/bootstrap/` | installation au démarrage, compte admin |
| `src/main/java/fr/polystack/auth/` | comptes, sessions, connexion |
| `src/main/java/fr/polystack/users/` | provisioning des utilisateurs, quota, kubeconfig |
| `src/main/java/fr/polystack/vms/`, `catalog/` | VM, images, gabarits |
| `src/main/java/fr/polystack/k8s/` | clients (admin, impersonation), apply, ressources KubeVirt |
| `src/main/resources/bootstrap/` | manifestes installés par l'API (versions figées) |
| `src/main/webui/` | console React |
| `deploy/install.yaml` | la seule chose que l'on applique |

## Publier l'image

L'image est construite et poussée par Jib sur `ghcr.io/catsuri33/polystack` (tags : version du pom
et `latest`). Il faut un jeton GitHub avec le droit `write:packages` :

```sh
./mvnw package -DskipTests \
  -Dquarkus.container-image.push=true \
  -Dquarkus.container-image.username=Catsuri33 \
  -Dquarkus.container-image.password="$GHCR_TOKEN"
```

Au premier push, rendre le paquet public (GitHub → Packages → polystack → Package settings) pour
que le cluster le tire sans secret. À chaque version, mettre à jour `<version>` dans `pom.xml`
**et** le tag de l'image dans `deploy/install.yaml`.
