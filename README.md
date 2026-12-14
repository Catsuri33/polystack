# PolyCloud

Un « OpenStack » léger sur Kubernetes : une console web React et une API Quarkus
pour lancer des machines virtuelles (KubeVirt) en libre-service.

> La ligne d'installation et la justification des choix arriveront ici.
> Le plan complet est dans `PLAN-polycloud.md` (hors dépôt pour l'instant).

## Développement

Depuis `SysAdmin/`, `nix develop ./nix` fournit Java 21, Maven, Node et kubectl.

```sh
cd polycloud
./mvnw quarkus:dev        # API sur :8080, console React (Vite) servie au même endroit
./mvnw package            # construit l'API + la console dans target/quarkus-app
```

- `src/main/java/` : API REST Quarkus
- `src/main/webui/` : console React (Vite), servie par Quarkus via Quinoa
