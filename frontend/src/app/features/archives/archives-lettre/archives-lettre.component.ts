import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ArchiveService, ArchiveDoc } from '../../../core/services/archive.service';

@Component({
  selector: 'app-archives-lettre',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './archives-lettre.component.html',
  styleUrls: ['../archives.shared.css'] // ✅ Utilise le CSS partagé
})
export class ArchivesLettreComponent implements OnInit {
  archives: ArchiveDoc[] = [];
  filteredArchives: ArchiveDoc[] = [];
  paginatedArchives: ArchiveDoc[] = [];

  isLoading = true;
  searchTerm = '';

  // Pagination
  currentPage = 1;
  itemsPerPage = 10;
  pageSizeOptions = [5, 10, 25, 50];

  constructor(private archiveService: ArchiveService) {}

  ngOnInit(): void {
    this.archiveService.getArchives('LETTRE_INVITATION').subscribe({
      next: (data) => {
        this.archives = data;
        this.applyFilter();
        this.isLoading = false;
      },
      error: () => { this.isLoading = false; }
    });
  }

  applyFilter(): void {
    if (!this.searchTerm) {
      this.filteredArchives = [...this.archives];
    } else {
      const term = this.searchTerm.toLowerCase();
      this.filteredArchives = this.archives.filter(a =>
          a.titreActivite.toLowerCase().includes(term) ||
          a.nomFichier.toLowerCase().includes(term)
      );
    }
    this.currentPage = 1;
    this.updatePagination();
  }

  onPageChange(page: number): void {
    if (page < 1 || page > this.totalPages) return;
    this.currentPage = page;
    this.updatePagination();
  }

  onItemsPerPageChange(): void {
    this.currentPage = 1;
    this.updatePagination();
  }

  private updatePagination(): void {
    const start = (this.currentPage - 1) * this.itemsPerPage;
    this.paginatedArchives = this.filteredArchives.slice(start, start + this.itemsPerPage);
  }

  get totalPages(): number {
    return Math.ceil(this.filteredArchives.length / this.itemsPerPage) || 1;
  }

  get pages(): number[] {
    const pages: number[] = [];
    const maxVisible = 5;
    let start = Math.max(1, this.currentPage - Math.floor(maxVisible / 2));
    const end = Math.min(this.totalPages, start + maxVisible - 1);
    if (end - start + 1 < maxVisible) start = Math.max(1, end - maxVisible + 1);
    for (let i = start; i <= end; i++) pages.push(i);
    return pages;
  }

  getStartIndex(): number {
    return this.filteredArchives.length === 0 ? 0 : (this.currentPage - 1) * this.itemsPerPage + 1;
  }

  getEndIndex(): number {
    return Math.min(this.currentPage * this.itemsPerPage, this.filteredArchives.length);
  }

  telecharger(doc: ArchiveDoc): void {
    this.archiveService.downloadArchive(doc.id).subscribe(blob => {
      const url = window.URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = doc.nomFichier;
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      window.URL.revokeObjectURL(url);
    });
  }
}