# Helm chart for Nexus with single sign-on and Docker repositories

Runs one Nexus with its data on a volume. Needs Kubernetes 1.28 or later and Helm 3 or 4.

The chart needs the image 1.0.0-rc6, which is not published yet. Until then, build it and set `image.repository` and
`image.tag`.

## Install

```shell
helm install nexus charts/nexus-oidc --namespace nexus --create-namespace \
  --set ingress.enabled=true --set ingress.host=nexus.example.com --set ingress.tls.secretName=nexus-tls
```

The notes shown afterwards say how to get the first password. Without an ingress, they show how to reach Nexus from your
own computer. All settings are explained in [values.yaml](values.yaml).

## Size

Nexus runs as **one pod**. A second one on the same data would destroy it, so there is no setting for it. To grow, give the
pod more:

| | For | CPU request | Memory | Volume |
|---|---|---|---|---|
| Small | a team | `500m` | `4Gi` | `50Gi` |
| Medium | several teams, many builds | `2` | `8Gi` | `200Gi` |
| Large | a company | `4` | `16Gi` | `500Gi` or more |

These are starting points, not measurements: watch the pod and adjust. Set the memory request and limit to the same value.
Half of it goes to the Java heap (`java.heapPercentage`). A change restarts the pod; Nexus is away for about a minute.

## Single sign-on

```shell
kubectl -n nexus create secret generic nexus-oidc --from-literal=clientSecret='...'
helm upgrade nexus charts/nexus-oidc -n nexus --reuse-values --set oidc.existingSecret=nexus-oidc
```

Enter everything else in the UI. The redirect URI for the provider is `https://nexus.example.com/oidc/callback`.

## Docker repositories

They work under the main address: `docker pull nexus.example.com/my-repo/app:1.0`. For an address of its own, give the
repository a port in its settings, and name that port here:

```yaml
dockerPorts:
  - name: images
    port: 5000
    host: images.example.com
```

The certificate has to be valid for that host name as well.

## Data

- The volume stays when you uninstall the release. Installing it again under the same name uses the same data.
- Use block storage, not NFS: the database is a file on the volume.
- Back up regularly: the database with the task *Admin - Backup H2 Database*, and the whole volume with snapshots.
- Before an upgrade, back up. Going back to an older version needs that backup.

## What the pod may do

It runs as user 200 without any special rights, with a read-only file system, and without access to the Kubernetes API. It
fits the *restricted* Pod Security Standard. `networkPolicy.enabled` limits who can reach it.
