import { provideZonelessChangeDetection } from '@angular/core';
import { bootstrapApplication } from '@angular/platform-browser';
import { IdePageComponent } from './ide/ide-page.component';

bootstrapApplication(IdePageComponent, {
  providers: [provideZonelessChangeDetection()],
}).catch(console.error);
