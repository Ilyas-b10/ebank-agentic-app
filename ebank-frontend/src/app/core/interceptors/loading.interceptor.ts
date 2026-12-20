import { HttpContextToken, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { finalize } from 'rxjs';
import { LoadingService } from '../services/loading.service';

/** A mettre a true pour une requete qui gere son propre indicateur (ex. : chat en streaming). */
export const SKIP_GLOBAL_SPINNER = new HttpContextToken<boolean>(() => false);

/** Compte les requetes en cours pour afficher le spinner global. */
export const loadingInterceptor: HttpInterceptorFn = (req, next) => {
  if (req.context.get(SKIP_GLOBAL_SPINNER)) {
    return next(req);
  }
  const loading = inject(LoadingService);
  loading.start();
  return next(req).pipe(finalize(() => loading.stop()));
};
