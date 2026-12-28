import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { StatementRun } from '../../core/models/statement.model';
import { StatementService } from '../../core/services/statement.service';
import { StatementRuns } from './statement-runs';

const run = (id: number, created: number, existing: number): StatementRun => ({
  id, month: '2026-11', status: 'COMPLETED', trigger: 'CONSEILLER', read: 7, created, existing,
  startedAt: '2026-12-28T10:00:00Z', endedAt: '2026-12-28T10:00:01Z',
});

function setup(service: Partial<StatementService>) {
  TestBed.configureTestingModule({ providers: [provideRouter([]), { provide: StatementService, useValue: service }] });
  const fixture = TestBed.createComponent(StatementRuns);
  fixture.detectChanges();
  const el: HTMLElement = fixture.nativeElement;
  const launch = () => {
    el.querySelector<HTMLElement>('[data-testid="launch"]')!.click();
    fixture.detectChanges();
  };
  return { el, launch };
}

describe('Conseiller, relevés mensuels', () => {
  it('lance le job, puis montre qu’une relance ne crée aucun doublon', () => {
    const done: StatementRun[] = [];
    const results = [run(1, 7, 0), run(2, 0, 7)];
    const { el, launch } = setup({
      getRuns: () => of([...done]),
      run: () => { const r = results.shift()!; done.unshift(r); return of(r); },
    });
    expect(el.textContent).toContain('Aucune exécution');

    launch();
    expect(el.querySelector('[data-testid="run-result"]')?.textContent).toContain('7 relevés créés, 0 relevé existait déjà');
    launch();
    expect(el.querySelector('[data-testid="run-result"]')?.textContent).toContain('0 relevé créé, 7 relevés existaient déjà');
    expect(el.querySelectorAll('[data-testid="run-row"]').length).toBe(2);
  });

  it('affiche l’échec du job', () => {
    const { el, launch } = setup({
      getRuns: () => of([]),
      run: () => throwError(() => new HttpErrorResponse({ status: 503 })),
    });
    launch();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('indisponible');
  });
});
