import { Component, OnInit } from '@angular/core';
import { bootstrapApplication } from '@angular/platform-browser';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
interface Source { id: string; documentId: string; source: string; chunkIndex: number; snippet: string; score: number }
interface Answer { answer: string; grounded: boolean; citations: Source[]; latencyMs: number; inputTokens: number | null; outputTokens: number | null }
interface Doc { id: string; filename: string; chunkCount: number; ingestedAt: string }
@Component({
  selector: 'app-root', standalone: true, imports: [CommonModule, FormsModule],
  template: `
    <header><a class="brand" href="/">◈ SupportLens</a><span>SUPPORT KNOWLEDGE WORKSPACE</span><a href="/swagger-ui.html">API reference</a></header>
    <main><aside>
      <p class="eyebrow">YOUR KNOWLEDGE BASE</p><h2>Better answers start here.</h2>
      <p class="muted">Add runbooks, FAQs, and troubleshooting guides. Every answer points back to your documents.</p>
      <label class="upload">{{ uploading ? 'Indexing document…' : '+ Add a document' }}
        <input type="file" accept=".md,.txt,.pdf,.docx" [disabled]="uploading" (change)="upload($event)"></label>
      <small>PDF, DOCX, Markdown or TXT · Up to 25 MB</small>
      <h3>Documents <span class="count">{{ documents.length }}</span></h3>
      <p *ngIf="!documents.length" class="muted">Your knowledge base is empty. Upload a sample guide to get started.</p>
      <article class="doc" *ngFor="let doc of documents"><strong>{{doc.filename}}</strong><small>{{doc.chunkCount}} passages · {{doc.ingestedAt | date:'mediumDate'}}</small><button [disabled]="deleting === doc.id" (click)="remove(doc)" [attr.aria-label]="'Delete ' + doc.filename">{{deleting === doc.id ? 'Deleting…' : 'Delete'}}</button></article>
      <p class="notice">Use public or synthetic documentation. Uploaded text is sent to the configured AI provider.</p>
    </aside><section class="workspace">
      <p class="eyebrow">ANSWERS WITH EVIDENCE</p><h1>Find the answer.<br><span>See the source.</span></h1>
      <p class="intro">Ask a support question. SupportLens searches your documentation and brings the relevant passages into focus.</p>
      <div class="suggestions"><button (click)="question='An order is stuck in Processing. What should I check?'">Order stuck in Processing</button><button (click)="question='How do I recover a failed webhook?'">Recover a failed webhook</button></div>
      <form (ngSubmit)="ask()"><label for="question">Your question</label><textarea id="question" name="question" [(ngModel)]="question" maxlength="2000" required placeholder="What do you need help with?"></textarea>
        <div class="form-footer"><small>{{question.length}} / 2000</small><button class="primary" type="submit" [disabled]="asking || !question.trim()">{{asking ? 'Searching your docs…' : 'Ask SupportLens'}}</button></div></form>
      <p *ngIf="error" class="error" role="alert">{{error}}</p>
      <p *ngIf="status" class="success" role="status">{{status}}</p>
      <div aria-live="polite" [attr.aria-busy]="asking">
        <article class="answer" *ngIf="answer"><div class="answer-head"><strong>{{answer.grounded ? 'Answer from your documentation' : 'More information needed'}}</strong><small>{{answer.latencyMs}} ms</small></div>
          <p class="answer-text">{{answer.answer}}</p>
          <div class="sources" *ngIf="answer.citations.length"><h3>Supporting passages</h3><details *ngFor="let source of answer.citations"><summary>{{source.source}} · Passage {{source.chunkIndex + 1}} · {{source.score | number:'1.2-2'}}</summary><p class="snippet">{{source.snippet}}</p><a [href]="'/api/documents/' + source.documentId + '/chunks'" target="_blank" rel="noopener">View stored passages</a></details></div>
          <small *ngIf="answer.inputTokens !== null">Model usage: {{answer.inputTokens}} input / {{answer.outputTokens}} output tokens</small>
        </article>
      </div><p class="footnote">Sources help you verify an answer. Check the passages before acting on critical information.</p>
    </section></main>`
})
class App implements OnInit {
  documents: Doc[] = []; question = ''; answer: Answer | null = null;
  uploading = false; asking = false; deleting = ''; error = ''; status = '';
  ngOnInit() { void this.load(); }
  async request<T>(url: string, options?: RequestInit): Promise<T> {
    const response = await fetch(url, options);
    if (!response.ok) {
      const problem = await response.json().catch(() => ({}));
      throw new Error(problem.detail || `Request failed (${response.status}). Please try again.`);
    }
    return response.status === 204 ? undefined as T : response.json() as Promise<T>;
  }
  async load() {
    try { this.documents = await this.request<Doc[]>('/api/documents'); }
    catch (e) { this.error = e instanceof Error ? e.message : 'Could not load documents.'; }
  }
  async upload(event: Event) {
    const input = event.target as HTMLInputElement; const file = input.files?.[0]; if (!file) return;
    this.error = ''; this.status = '';
    if (file.size > 25 * 1024 * 1024) { this.error = 'Choose a file smaller than 25 MB.'; input.value = ''; return; }
    const body = new FormData(); body.append('file', file); this.uploading = true;
    try { await this.request('/api/documents', {method: 'POST', body}); this.status = `${file.name} is ready to search.`; await this.load(); }
    catch (e) { this.error = e instanceof Error ? e.message : 'Upload failed.'; }
    finally { this.uploading = false; input.value = ''; }
  }
  async ask() {
    if (!this.question.trim() || this.asking) return;
    this.asking = true; this.error = ''; this.status = ''; this.answer = null;
    try { this.answer = await this.request<Answer>('/api/chat', {method: 'POST', headers: {'Content-Type': 'application/json'}, body: JSON.stringify({question: this.question})}); }
    catch (e) { this.error = e instanceof Error ? e.message : 'Could not answer the question.'; }
    finally { this.asking = false; }
  }
  async remove(doc: Doc) {
    if (!window.confirm(`Delete ${doc.filename} and its indexed passages?`)) return;
    this.deleting = doc.id; this.error = ''; this.status = '';
    try { await this.request('/api/documents/' + doc.id, {method: 'DELETE'}); this.answer = null; await this.load(); this.status = `${doc.filename} deleted.`; }
    catch (e) { this.error = e instanceof Error ? e.message : 'Delete failed.'; }
    finally { this.deleting = ''; }
  }
}
bootstrapApplication(App).catch(console.error);
