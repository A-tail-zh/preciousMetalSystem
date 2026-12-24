export function contractLossText(step: {loss?: string | number | null; lossUnit?: string}) {
  if (step.loss == null || step.loss === '') return '—'
  const value = String(step.loss).replace(/(\.\d*?[1-9])0+$|\.0+$/, '$1')
  return step.lossUnit === 'PERCENT' ? value + '%' : value
}
