# PolyCloud

Un « OpenStack » léger sur Kubernetes : une console web React et une API Quarkus
pour lancer des machines virtuelles (KubeVirt) en libre-service.

## Installation

Sur un cluster Kubernetes nu (réseau de pods et rien d'autre) :

```sh
kubectl apply --server-side -f https://raw.githubusercontent.com/Catsuri33/polycloud/main/deploy/install.yaml
```

- La console est ensuite sur `http://<IP d'un nœud>:30080` ; elle affiche l'avancement
  de l'installation (KubeVirt, CDI, images…) jusqu'à ce qu'elle soit finie.
- Compte `admin`, mot de passe :
  ```sh
  kubectl -n polycloud get secret polycloud-initial-admin -o jsonpath='{.data.password}' | base64 -d
  ```
- La commande peut être relancée : elle ne casse et ne duplique rien.

> La justification complète des choix arrivera ici (étape 7).

## Développement

Depuis `SysAdmin/`, `nix develop ./nix` fournit Java 21, Maven, Node et kubectl.

```sh
./mvnw quarkus:dev        # API sur :8080, console React (Vite) servie au même endroit
./mvnw package            # construit l'API + la console dans target/quarkus-app
```

- `src/main/java/` : API REST Quarkus (`bootstrap/` : installation au démarrage)
- `src/main/resources/bootstrap/` : manifestes installés par l'API (versions figées)
- `src/main/webui/` : console React (Vite), servie par Quarkus via Quinoa
- `deploy/install.yaml` : la seule chose que l'utilisateur applique

## Publier l'image

L'image est construite et poussée par Jib, sans Docker, sur `ghcr.io/catsuri33/polycloud`
(tags : version du pom et `latest`). Il faut un jeton GitHub avec le droit `write:packages` :

```sh
./mvnw package -DskipTests \
  -Dquarkus.container-image.push=true \
  -Dquarkus.container-image.username=Catsuri33 \
  -Dquarkus.container-image.password="$GHCR_TOKEN"
```

Au premier push, rendre le paquet public (GitHub → Packages → polycloud → Package settings)
pour que le cluster puisse le tirer sans secret. À chaque nouvelle version, mettre à jour
`<version>` dans `pom.xml` **et** le tag de l'image dans `deploy/install.yaml`.
