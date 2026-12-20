import { afterRenderEffect, Component, DestroyRef, ElementRef, inject, input, viewChild } from '@angular/core';
import { BarController, BarElement, CategoryScale, Chart, LinearScale, Plugin, Tooltip } from 'chart.js';
import { ThemeService } from '../core/services/theme.service';
import { formatMoney } from '../core/utils/format';

Chart.register(BarController, BarElement, CategoryScale, LinearScale, Tooltip);

/**
 * Graphique en barres (Chart.js) qui suit le theme clair / sombre. Le montant de chaque barre est ecrit
 * au-dessus d'elle (lisible sans survol) ; chaque barre garde la couleur donnee par le parent.
 */
@Component({
  selector: 'app-balance-chart',
  template: `<div class="chart-box"><canvas #canvas role="img" [attr.aria-label]="ariaLabel()"></canvas></div>`,
})
export class BalanceChart {
  readonly labels = input.required<string[]>();
  readonly values = input.required<number[]>();
  readonly colors = input<string[]>(['#10b981', '#3b82f6', '#f59e0b', '#8b5cf6']);
  readonly currency = input('MAD');
  readonly ariaLabel = input('Graphique');

  private readonly canvas = viewChild.required<ElementRef<HTMLCanvasElement>>('canvas');
  private readonly theme = inject(ThemeService);
  private chart?: Chart<'bar'>;
  private chartDark?: boolean;

  constructor() {
    afterRenderEffect(() => this.render(this.labels(), this.values(), this.colors(), this.theme.theme() === 'dark'));
    inject(DestroyRef).onDestroy(() => this.chart?.destroy());
  }

  private render(labels: string[], values: number[], colors: string[], dark: boolean): void {
    const background = labels.map((_, i) => colors[i % colors.length]);
    // rafraichissement temps reel : seules les donnees changent, le graphique n'est pas recree
    if (this.chart && this.chartDark === dark) {
      this.chart.data.labels = labels;
      this.chart.data.datasets[0].data = values;
      this.chart.data.datasets[0].backgroundColor = background;
      this.chart.update();
      return;
    }
    this.chart?.destroy();
    this.chartDark = dark;
    const text = dark ? '#cbd5e1' : '#475569';
    const strong = dark ? '#f1f5f9' : '#0f172a';
    const grid = dark ? 'rgba(148, 163, 184, 0.15)' : 'rgba(15, 23, 42, 0.07)';
    const currency = this.currency();
    const valueLabels: Plugin<'bar'> = {
      id: 'valueLabels',
      afterDatasetsDraw: (chart) => {
        const ctx = chart.ctx;
        ctx.save();
        ctx.font = '700 12px system-ui, -apple-system, "Segoe UI", sans-serif';
        ctx.fillStyle = strong;
        ctx.textAlign = 'center';
        ctx.textBaseline = 'bottom';
        const data = chart.data.datasets[0].data as number[];
        chart.getDatasetMeta(0).data.forEach((bar, i) => {
          ctx.fillText(formatMoney(data[i] ?? 0, currency), bar.x, bar.y - 6);
        });
        ctx.restore();
      },
    };
    this.chart = new Chart(this.canvas().nativeElement, {
      type: 'bar',
      data: {
        labels,
        datasets: [
          {
            label: 'Solde total',
            data: values,
            backgroundColor: background,
            borderRadius: 14,
            borderSkipped: false,
            maxBarThickness: 80,
          },
        ],
      },
      plugins: [valueLabels],
      options: {
        responsive: true,
        maintainAspectRatio: false,
        animation: { duration: 900, easing: 'easeOutQuart' },
        layout: { padding: { top: 8 } },
        plugins: {
          legend: { display: false },
          tooltip: { callbacks: { label: (ctx) => formatMoney(ctx.parsed.y ?? 0, currency) } },
        },
        scales: {
          x: { ticks: { color: text, font: { weight: 600 } }, grid: { display: false }, border: { display: false } },
          y: {
            beginAtZero: true,
            grace: '12%',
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
