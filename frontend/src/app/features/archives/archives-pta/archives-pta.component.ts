import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { PtaService, PtaDocument } from '../../../core/services/pta.service';

@Component({
    selector: 'app-archives-pta',
    standalone: true,
    imports: [CommonModule, FormsModule],
    templateUrl: './archives-pta.component.html',
    styleUrls: ['../archives.shared.css']
})
export class ArchivesPtaComponent implements OnInit {
    documents: PtaDocument[] = [];
    filteredDocuments: PtaDocument[] = [];
    paginatedDocuments: PtaDocument[] = [];

    isLoading = true;
    searchTerm = '';
    dateDebut = '';
    dateFin = '';

    currentPage = 1;
    itemsPerPage = 10;
    pageSizeOptions = [5, 10, 25, 50];

    // Import
    showImportModal = false;
    fileToImport: File | null = null;
    titreDocument = '';
    dateDocument = '';
    isImporting = false;

    constructor(private ptaService: PtaService) {}

    ngOnInit(): void {
        this.loadDocuments();
    }

    loadDocuments(): void {
        this.isLoading = true;
        this.ptaService.getDocuments(
            this.dateDebut || undefined,
            this.dateFin || undefined
        ).subscribe({
            next: (data) => {
                this.documents = data;
                this.applyFilter();
                this.isLoading = false;
            },
            error: () => { this.isLoading = false; }
        });
    }

    applyFilter(): void {
        let filtered = [...this.documents];

        if (this.searchTerm) {
            const term = this.searchTerm.toLowerCase();
            filtered = filtered.filter(d =>
                d.titre?.toLowerCase().includes(term) ||
                d.nomFichier?.toLowerCase().includes(term)
            );
        }

        this.filteredDocuments = filtered;
        this.currentPage = 1;
        this.updatePagination();
    }

    onDateFilterChange(): void {
        // ✅ Vérification : date de fin ne peut pas être avant date de début
        if (this.dateDebut && this.dateFin && this.dateFin < this.dateDebut) {
            alert('La date de fin ne peut pas être antérieure à la date de début.');
            this.dateFin = '';
            return;
        }
        // ✅ Recharge avec les dates passées au backend
        this.loadDocuments();
    }

    resetDateFilter(): void {
        this.dateDebut = '';
        this.dateFin = '';
        this.loadDocuments();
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
        this.paginatedDocuments = this.filteredDocuments.slice(start, start + this.itemsPerPage);
    }

    get totalPages(): number {
        return Math.ceil(this.filteredDocuments.length / this.itemsPerPage) || 1;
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
        return this.filteredDocuments.length === 0 ? 0 : (this.currentPage - 1) * this.itemsPerPage + 1;
    }

    getEndIndex(): number {
        return Math.min(this.currentPage * this.itemsPerPage, this.filteredDocuments.length);
    }

    // ===== IMPORT =====
    ouvrirImportModal(): void {
        this.fileToImport = null;
        this.titreDocument = '';
        this.dateDocument = new Date().toISOString().split('T')[0];
        this.showImportModal = true;
    }

    closeImportModal(): void {
        this.showImportModal = false;
    }

    onFileSelected(event: any): void {
        const file = event.target.files?.[0];
        if (file) this.fileToImport = file;
    }

    lancerImport(): void {
        if (!this.fileToImport) {
            alert('Veuillez sélectionner un fichier');
            return;
        }
        if (!this.titreDocument) {
            alert('Le titre est obligatoire');
            return;
        }

        this.isImporting = true;
        this.ptaService.importer(this.fileToImport, this.titreDocument, this.dateDocument).subscribe({
            next: () => {
                this.closeImportModal();
                this.loadDocuments();
                this.isImporting = false;
            },
            error: (err) => {
                alert('Erreur : ' + (err.error?.message || 'Import impossible'));
                this.isImporting = false;
            }
        });
    }

    // ===== TÉLÉCHARGEMENT & SUPPRESSION =====
    telecharger(doc: PtaDocument): void {
        this.ptaService.telecharger(doc.id).subscribe(blob => {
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

    supprimer(doc: PtaDocument): void {
        if (!confirm(`Supprimer "${doc.titre}" ?`)) return;
        this.ptaService.supprimer(doc.id).subscribe({
            next: () => this.loadDocuments(),
            error: () => alert('Erreur suppression')
        });
    }

    getIcone(type: string): string {
        if (type === 'PDF') return '📕';
        if (type === 'XLSX' || type === 'XLS') return '📗';
        if (type === 'CSV') return '📊';
        if (type === 'PPTX' || type === 'PPT') return '📙';
        return '📄';
    }

    formatTaille(octets?: number): string {
        if (!octets) return '-';
        if (octets < 1024) return octets + ' B';
        if (octets < 1024 * 1024) return Math.round(octets / 1024) + ' Ko';
        return Math.round(octets / (1024 * 1024)) + ' Mo';
    }
}