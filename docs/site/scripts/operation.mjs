const title = name => name.split(/[._-]/).map(s => s.charAt(0).toUpperCase() + s.slice(1)).join('')
const type = s => (s.model || (s.items ? (s.type === 'MAP' ? 'map of ' : 'array of ') + type(s.items)
  : (s.type ?? 'OBJECT').toLowerCase())) + (s.nullable ? ' or null' : '')

export function contractDetails(item, op, models, escape, code) {
  const parts = []
  function table(heading, shape) {
    if (!shape) return
    if (shape.oneOf) {
      shape.oneOf.forEach((choice,i) => table(heading + ' · option ' + (i+1), choice))
      return
    }
    const rows = []
    function visit(node, prefix = '', seen = []) {
      if (node.model) {
        if (seen.includes(node.model)) return
        return visit(models[node.model],prefix,[...seen,node.model])
      }
      if (node.items) return visit(node.items,prefix+'[]',seen)
      for (const f of node.fields ?? []) {
        const path = prefix ? prefix + '.' + f.name : f.name
        const s = f.shape
        const notes = [f.description]
        if (s.allowedValues) notes.push('Values: ' + s.allowedValues.join(', ') + '.')
        if (s.minimum != null) notes.push('Min ' + s.minimum + '.')
        if (s.maximum != null) notes.push('Max ' + s.maximum + '.')
        if ('defaultValue' in f) notes.push('Default: ' + JSON.stringify(f.defaultValue) + '.')
        if (f.feature) notes.push('Requires ' + f.feature + (f.featureAbove == null ? '' : ' above ' + f.featureAbove) + '.')
        rows.push('| ' + code(path) + ' | ' + escape(type(s)) + ' | ' +
          (f.required === false || 'defaultValue' in f ? 'Optional' : 'Required') + ' | ' +
          escape(notes.join(' ').replaceAll('\n',' ')) + ' |')
        visit(s,path,seen)
      }
    }
    visit(shape)
    if (rows.length) parts.push('**' + heading + '**', ['| Field | Type | Presence | Description |','|---|---|---|---|',...rows].join('\n'))
    else if (shape.type) parts.push('**' + heading + '** ' + escape(type(shape)))
  }
  table('Parameters', op.inputs)
  table('Result', op.outputs)
  table('Event data', op.payload)
  if (op.errors?.length) parts.push('**Errors**',op.errors.map(e =>
    '- ' + code(e.code) + ' (' + escape(e.type) + ') — ' + escape(e.description)).join('\n'))
  const label = title(op.name.slice(item.id.length+1))
  const method = op.event ? 'on' + label.replace(/^On/, '') : label.charAt(0).toLowerCase()+label.slice(1)
  const editable = !!(op.inputs?.fields?.length || op.inputs?.oneOf || op.inputs?.model || op.inputs?.open)
  const data = { editable, id:item.id, name:op.name, event:op.event, clientClass:title(item.id)+'Client', method, examples:op.examples }
  parts.push('<OperationExamples source="' + encodeURIComponent(JSON.stringify(data)) + '" />')
  return parts
}
