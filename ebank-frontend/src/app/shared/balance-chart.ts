import { afterRenderEffect, Component, DestroyRef, ElementRef, inject, input, viewChild } from '@angular/core';
import { BarController, BarElement, CategoryScale, Chart, LinearScale, Tooltip } from 'chart.js';
import { ThemeService } from '../core/services/theme.service';
import { formatMoney } from '../core/utils/format';

Chart.register(BarController, BarElement, CategoryScale, LinearScale, Tooltip);

/** Graphique en barres (Chart.js) qui suit le theme clair / sombre. */
@Component({
  selector: 'app-balance-chart',
  template: `<div class="chart-box"><canvas #canvas role="img" [attr.aria-label]="ariaLabel()"></canvas></div>`,
})
export class BalanceChart {
  readonly labels = input.required<string[]>();
  readonly values = input.required<number[]>();
  readonly currency = input('MAD');
  readonly ariaLabel = input('Graphique');

  private readonly canvas = viewChild.required<ElementRef<HTMLCanvasElement>>('canvas');
  private readonly theme = inject(ThemeService);
  private chart?: Chart;

  constructor() {
    afterRenderEffect(() => this.render(this.labels(), this.values(), this.theme.theme() === 'dark'));
    inject(DestroyRef).onDestroy(() => this.chart?.destroy());
  }

  private render(labels: string[], values: number[], dark: boolean): void {
    this.chart?.destroy();
    const text = dark ? '#cbd5e1' : '#475569';
    const grid = dark ? 'rgba(148, 163, 184, 0.15)' : 'rgba(15, 23, 42, 0.07)';
    const currency = this.currency();
    this.chart = new Chart(this.canvas().nativeElement, {
      type: 'bar',
      data: {
        labels,
        datasets: [
          {
            label: 'Solde total',
            data: values,
            backgroundColor: ['#10b981', '#3b82f6', '#f59e0b', '#8b5cf6'],
            borderRadius: 14,
            borderSkipped: false,
            maxBarThickness: 80,
          },
        ],
      },
      options: {
        responsive: true,
        maintainAspectRatio: false,
        animation: { duration: 900, easing: 'easeOutQuart' },
        plugins: {
          legend: { display: false },
          tooltip: { callbacks: { label: (ctx) => formatMoney(ctx.parsed.y ?? 0, currency) } },
        },
        scales: {
          x: { ticks: { color: text, font: { weight: 600 } }, grid: { display: false }, border: { display: false } },
          y: {
            beginAtZero: true,
            ticks: {
              color: text,
              callback: (v) => new Intl.NumberFormat('fr-FR', { notation: 'compact' }).format(Number(v)),
            },
            grid: { color: grid },
            border: { display: false },
          },
        },
      },
    });
  }
}
