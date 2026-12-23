import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Subject, of } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { ClientChatResponse, ClientChatService } from '../../core/services/client-chat.service';
import { CreditService } from '../../core/services/credit.service';
import { ClientAssistant } from './client-assistant';

function memoryStorage(): Storage {
  const data = new Map<string, string>();
  return {
    get length() { return data.size; },
    clear: () => data.clear(),
    getItem: (k: string) => data.get(k) ?? null,
    key: (i: number) => [...data.keys()][i] ?? null,
    removeItem: (k: string) => void data.delete(k),
    setItem: (k: string, v: string) => void data.set(k, String(v)),
  };
}

function setup() {
  vi.stubGlobal('localStorage', memoryStorage());
  let reply = new Subject<ClientChatResponse>();
  const send = vi.fn(() => {
    reply = new Subject<ClientChatResponse>();
    return reply;
  });
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      { provide: AuthService, useValue: { username: () => 'client1' } },
      { provide: ClientChatService, useValue: { send, forget: () => of(undefined) } },
      {
        provide: CreditService,
        useValue: { simulate: () => of({ amount: 80000, durationMonths: 60, annualRate: 5.5, monthlyPayment: 1528.09, totalRepaid: 91685.4, totalCost: 11685.4 }) },
      },
    ],
  });
  const fixture = TestBed.createComponent(ClientAssistant);
  fixture.detectChanges();
  const el: HTMLElement = fixture.nativeElement;
  const answer = (res: Partial<ClientChatResponse>) => {
    reply.next({ conversationId: 'c', response: '', pendingDraft: null, createdReference: null, ...res });
    reply.complete();
    fixture.detectChanges();
  };
  const ask = (text: string) => {
    const area = el.querySelector('textarea')!;
    area.value = text;
    area.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    (el.querySelector('.as-send') as HTMLButtonElement).click();
    fixture.detectChanges();
  };
  const card = () => el.querySelector('[data-testid="draft-card"]') as HTMLElement;
  return { fixture, el, send, answer, ask, card };
}

describe('Mon assistant', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('carte de confirmation distincte, puis demande enregistrée', () => {
    const { el, send, answer, ask, card, fixture } = setup();
    ask('Je voudrais un crédit de 80 000 MAD sur 5 ans');
    expect(el.querySelector('.as-bubble')?.textContent).toContain('80 000');
    expect(el.querySelector('.as-typing')).not.toBeNull();
    answer({ response: 'Voici le récapitulatif.', pendingDraft: { amount: 80000, durationMonths: 60 } });

    expect(card().dataset['state']).toBe('pending');
    expect(card().textContent).toContain('Brouillon, non enregistré');
    expect(card().textContent).toContain('Expire dans 15 min');
    expect(card().textContent).toContain('1\u00a0528,09');

    (el.querySelector('[data-testid="confirm-draft"]') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(send).toHaveBeenLastCalledWith('Oui, je confirme', expect.any(String));
    expect(card().dataset['state']).toBe('saving');

    answer({ response: 'C’est fait.', createdReference: 'CR-2026-0149' });
    expect(card().dataset['state']).toBe('done');
    expect(card().textContent).toContain('Référence CR-2026-0149');
  });

  it('annulation', () => {
    const { el, answer, ask, card, fixture } = setup();
    ask('Crédit de 80 000 sur 5 ans');
    answer({ response: 'Récapitulatif', pendingDraft: { amount: 80000, durationMonths: 60 } });
    const cancel = Array.from(el.querySelectorAll('.as-card button')).find((b) => b.textContent?.includes('Annuler')) as HTMLButtonElement;
    cancel.click();
    fixture.detectChanges();
    answer({ response: 'Demande abandonnée.' });
    expect(card().dataset['state']).toBe('cancelled');
    expect(card().querySelector('button')).toBeNull();
  });

  it('expirée après 15 minutes', () => {
    vi.useFakeTimers();
    try {
      const { answer, ask, card, fixture } = setup();
      ask('Crédit de 80 000 sur 5 ans');
      answer({ response: 'Récapitulatif', pendingDraft: { amount: 80000, durationMonths: 60 } });
      vi.advanceTimersByTime(16 * 60_000);
      fixture.detectChanges();
      expect(card().dataset['state']).toBe('expired');
      expect(card().textContent).toContain('Ce brouillon a expiré');
    } finally {
      vi.useRealTimers();
    }
  });
});
