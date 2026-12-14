// Quota resources: Kubernetes key, PolyStack quota field, label.
export const QUOTA_FIELDS = [
  { key: 'count/virtualmachines.kubevirt.io', field: 'vms', label: 'VMs', type: 'number' },
  { key: 'pods', field: 'pods', label: 'Pods', type: 'number' },
  { key: 'requests.cpu', field: 'cpu', label: 'CPU', type: 'text', hint: 'e.g. 4 or 500m' },
  { key: 'requests.memory', field: 'memory', label: 'Memory', type: 'text', hint: 'e.g. 4Gi' },
  { key: 'requests.storage', field: 'storage', label: 'Storage', type: 'text', hint: 'e.g. 20Gi' },
  { key: 'requests.nvidia.com/gpu', field: 'gpus', label: 'GPUs', type: 'number' },
]

export const DEFAULT_QUOTA = { vms: 2, pods: 10, cpu: '4', memory: '4Gi', storage: '20Gi', gpus: 0 }

// "used / limit" for one resource.
export function usage(quota, used, f) {
  return `${used?.[f.key] ?? '0'} / ${quota?.[f.field] ?? '—'}`
}
