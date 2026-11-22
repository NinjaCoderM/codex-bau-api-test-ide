import { provideZonelessChangeDetection } from '@angular/core';
import { bootstrapApplication } from '@angular/platform-browser';
import { EditorComponent } from './editor.component';

bootstrapApplication(EditorComponent, {
  providers: [provideZonelessChangeDetection()],
}).catch(console.error);
