// Ressources du quota : clé Kubernetes, champ du quota PolyStack, libellé.
export const QUOTA_FIELDS = [
  { key: 'count/virtualmachines.kubevirt.io', field: 'vms', label: 'VM', type: 'number' },
  { key: 'pods', field: 'pods', label: 'Pods', type: 'number' },
  { key: 'requests.cpu', field: 'cpu', label: 'Processeur', type: 'text', hint: 'ex. 4 ou 500m' },
  { key: 'requests.memory', field: 'memory', label: 'Mémoire', type: 'text', hint: 'ex. 4Gi' },
  { key: 'requests.storage', field: 'storage', label: 'Stockage', type: 'text', hint: 'ex. 20Gi' },
  { key: 'requests.nvidia.com/gpu', field: 'gpus', label: 'GPU', type: 'number' },
]

export const DEFAULT_QUOTA = { vms: 2, pods: 10, cpu: '4', memory: '4Gi', storage: '20Gi', gpus: 0 }

// « utilisé / maximum » pour une ressource.
export function usage(quota, used, f) {
  return `${used?.[f.key] ?? '0'} / ${quota?.[f.field] ?? '—'}`
}
