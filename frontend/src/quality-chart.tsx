import { Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import type { EvaluationMetric } from './contracts'
import { configurationNames, percent } from './format'

export default function QualityChart({ metrics, k }: { metrics: EvaluationMetric[]; k: number }) {
  const data = metrics.map(metric => ({ method: configurationNames[metric.configuration], precision: metric.precisionAtK, recall: metric.recallAtK }))
  const precision = data.some(metric => metric.precision != null)
  const recall = data.some(metric => metric.recall != null)
  if (!precision && !recall) return null
  const measures = precision && recall ? 'precision and recall' : precision ? 'precision' : 'recall'
  return <section className="quality-chart" aria-label={'Chart of ' + measures + ' at ' + k}>
    <div className="chart-key" aria-hidden="true">{precision && <span><i />Precision</span>}{recall && <span className="chart-key-recall"><i />Recall</span>}</div>
    <div className="chart-frame" aria-hidden="true">
      <ResponsiveContainer width="100%" height={Math.max(220, data.length * 54)}>
        <BarChart layout="vertical" data={data} barSize={12} margin={{ left: 3, right: 10, top: 6, bottom: 8 }}>
          <CartesianGrid horizontal={false} stroke="#e4eaf1" strokeDasharray="3 4" />
          <XAxis type="number" domain={[0, 1]} ticks={[0, .25, .5, .75, 1]} tickFormatter={value => percent(value)}
            axisLine={false} tickLine={false} tick={{ fill: '#53657a', fontSize: 11 }} />
          <YAxis dataKey="method" type="category" width={136} axisLine={false} tickLine={false} tick={{ fill: '#415168', fontSize: 12 }} />
          <Tooltip formatter={value => typeof value === 'number' ? percent(value) : 'Not recorded'} cursor={{ fill: '#eef3f9' }} />
          {precision && <Bar dataKey="precision" name="Precision" fill="#294dce" radius={[0, 3, 3, 0]} isAnimationActive={false} />}
          {recall && <Bar dataKey="recall" name="Recall" fill="#78a9f6" radius={[0, 3, 3, 0]} isAnimationActive={false} />}
        </BarChart>
      </ResponsiveContainer>
    </div>
  </section>
}
