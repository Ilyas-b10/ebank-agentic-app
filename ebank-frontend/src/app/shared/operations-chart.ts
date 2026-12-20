import { afterRenderEffect, Component, DestroyRef, ElementRef, inject, input, viewChild } from '@angular/core';
import { BarController, BarElement, CategoryScale, Chart, Legend, LinearScale, Tooltip } from 'chart.js';
import { TimelinePoint } from '../core/models/analytics.model';
import { ThemeService } from '../core/services/theme.service';
import { formatMoney } from '../core/utils/format';

Chart.register(BarController, BarElement, CategoryScale, LinearScale, Tooltip, Legend);

/**
 * Debits et credits par tranche de temps (Chart.js). Une mise a jour temps reel ne fait que remplacer les
 * donnees (pas de nouvelle animation complete) ; le graphique est recree seulement au changement de theme.
 */
@Component({
  selector: 'app-operations-chart',
  template: `<div class="chart-box"><canvas #canvas role="img" aria-label="Débits et crédits par période"></canvas></div>`,
})
export class OperationsChart {
  readonly points = input.required<TimelinePoint[]>();
  /** Pas de la serie (ISO-8601 : PT1M, PT1H, PT24H) : choisit le format des etiquettes. */
  readonly bucket = input.required<string>();

  private readonly canvas = viewChild.required<ElementRef<HTMLCanvasElement>>('canvas');
  private readonly theme = inject(ThemeService);
  private chart?: Chart<'bar'>;
  private chartDark?: boolean;

  constructor() {
    afterRenderEffect(() => this.render(this.points(), this.bucket(), this.theme.theme() === 'dark'));
    inject(DestroyRef).onDestroy(() => this.chart?.destroy());
  }

  private render(points: TimelinePoint[], bucket: string, dark: boolean): void {
    const labels = points.map((p) => label(p.start, bucket));
    const credits = points.map((p) => p.creditTotal);
    const debits = points.map((p) => p.debitTotal);
    if (this.chart && this.chartDark === dark) {
      this.chart.data.labels = labels;
      this.chart.data.datasets[0].data = credits;
      this.chart.data.datasets[1].data = debits;
      this.chart.update();
      return;
    }
    this.chart?.destroy();
    this.chartDark = dark;
    const text = dark ? '#cbd5e1' : '#475569';
    const grid = dark ? 'rgba(148, 163, 184, 0.15)' : 'rgba(15, 23, 42, 0.07)';
    this.chart = new Chart(this.canvas().nativeElement, {
      type: 'bar',
      data: {
        labels,
        datasets: [
          { label: 'Crédits', data: credits, backgroundColor: '#10b981', borderRadius: 6, maxBarThickness: 28 },
          { label: 'Débits', data: debits, backgroundColor: '#f43f5e', borderRadius: 6, maxBarThickness: 28 },
        ],
      },
      options: {
        responsive: true,
        maintainAspectRatio: false,
        animation: { duration: 500 },
        interaction: { mode: 'index', intersect: false },
        plugins: {
          legend: { position: 'bottom', labels: { color: text, usePointStyle: true, boxWidth: 8 } },
          tooltip: { callbacks: { label: (ctx) => `${ctx.dataset.label} : ${formatMoney(ctx.parsed.y ?? 0)}` } },
        },
        scales: {
          x: {
            ticks: { color: text, maxRotation: 0, autoSkip: true, maxTicksLimit: 12 },
            grid: { display: false },
            border: { display: false },
          },
          y: {
            beginAtZero: true,
            ticks: { color: text, callback: (v) => new Intl.NumberFormat('fr-FR', { notation: 'compact' }).format(Number(v)) },
            grid: { color: grid },
            border: { display: false },
          },
        },
      },
    });
  }
}

function label(iso: string, bucket: string): string {
  const d = new Date(iso);
  if (bucket === 'PT24H') {
    return d.toLocaleDateString('fr-FR', { weekday: 'short', day: '2-digit', month: '2-digit' });
  }
  return d.toLocaleTimeString('fr-FR', { hour: '2-digit', minute: '2-digit' });
}
