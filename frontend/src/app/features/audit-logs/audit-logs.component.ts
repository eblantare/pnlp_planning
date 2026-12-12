import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import {
    AuditLogService, AuditLog, AuditFilters
} from '../../core/services/audit-log.service';
import { AgentService } from '../../core/services/agent.service';
import { UtilisateurService, Utilisateur } from '../../core/services/utilisateur.service';
import { ExportService } from '../../core/services/export.service';

@Component({
    selector: 'app-audit-logs',
    standalone: true,
    imports: [CommonModule, FormsModule],
    templateUrl: './audit-logs.component.html',
    styleUrls: ['./audit-logs.component.css']
})
export class AuditLogsComponent implements OnInit {
    logs: AuditLog[] = [];
    utilisateurs: Utilisateur[] = [];

    actions: string[] = [];
    entites: string[] = [];

    // Filtres
    filterUtilisateurId = '';
    filterAction = '';
    filterEntite = '';
    filterDateDebut = '';
    filterDateFin = '';
    filterSearch = '';

    // Pagination
    currentPage = 0;
    pageSize = 25;
    totalItems = 0;
    totalPages = 0;
    pageSizeOptions = [10, 25, 50, 100];

    // Détail
    showDetailModal = false;
    selectedLog: AuditLog | null = null;

    isLoading = false;
    errorMessage = '';

    Math = Math;

    constructor(
        private auditLogService: AuditLogService,
        private utilisateurService: UtilisateurService,
        private exportService: ExportService
    ) { }

    ngOnInit(): void {
        this.loadReferentiels();
        this.loadLogs();
    }

    loadReferentiels(): void {
        this.auditLogService.getActions().subscribe(a => this.actions = a);
        this.auditLogService.getEntites().subscribe(e => this.entites = e);
        this.utilisateurService.getAllUtilisateurs().subscribe({
            next: (u) => this.utilisateurs = u,
            error: () => { /* silencieux */ }
        });
    }

    loadLogs(): void {
        this.isLoading = true;
        const filters: AuditFilters = {
            utilisateurId: this.filterUtilisateurId || undefined,
            action: this.filterAction || undefined,
            entite: this.filterEntite || undefined,
            dateDebut: this.filterDateDebut ? `${this.filterDateDebut}T00:00:00` : undefined,
            dateFin: this.filterDateFin ? `${this.filterDateFin}T23:59:59` : undefined,
            search: this.filterSearch || undefined,
            page: this.currentPage,
            size: this.pageSize
        };

        this.auditLogService.search(filters).subscribe({
            next: (r) => {
                this.logs = r.content;
                this.totalItems = r.totalElements;
                this.totalPages = r.totalPages;
                this.isLoading = false;
            },
            error: () => {
                this.errorMessage = 'Erreur lors du chargement du journal d\'audit';
                this.isLoading = false;
            }
        });
    }

    applyFilters(): void {
        this.currentPage = 0;
        this.loadLogs();
    }

    resetFilters(): void {
        this.filterUtilisateurId = '';
        this.filterAction = '';
        this.filterEntite = '';
        this.filterDateDebut = '';
        this.filterDateFin = '';
        this.filterSearch = '';
        this.currentPage = 0;
        this.loadLogs();
    }

    hasActiveFilters(): boolean {
        return !!(this.filterUtilisateurId || this.filterAction || this.filterEntite
            || this.filterDateDebut || this.filterDateFin || this.filterSearch);
    }

    onPageChange(page: number): void {
        if (page < 0 || page >= this.totalPages) return;
        this.currentPage = page;
        this.loadLogs();
    }

    onPageSizeChange(): void {
        this.currentPage = 0;
        this.loadLogs();
    }

    get pages(): number[] {
        const pages: number[] = [];
        const maxVisible = 5;
        let start = Math.max(0, this.currentPage - Math.floor(maxVisible / 2));
        let end = Math.min(this.totalPages - 1, start + maxVisible - 1);
        if (end - start + 1 < maxVisible) start = Math.max(0, end - maxVisible + 1);
        for (let i = start; i <= end; i++) pages.push(i);
        return pages;
    }

    getStartIndex(): number {
        return this.totalItems === 0 ? 0 : this.currentPage * this.pageSize + 1;
    }

    getEndIndex(): number {
        return Math.min((this.currentPage + 1) * this.pageSize, this.totalItems);
    }

    viewDetail(log: AuditLog): void {
        this.selectedLog = log;
        this.showDetailModal = true;
    }

    closeDetailModal(): void {
        this.showDetailModal = false;
        this.selectedLog = null;
    }

    formatDetails(details: any): string {
        if (!details) return 'Aucun détail';
        try { return JSON.stringify(details, null, 2); }
        catch { return String(details); }
    }

    // ============================================================
    // Helpers d'affichage
    // ============================================================

    getActionLabel(action: string): string {
        const labels: { [k: string]: string } = {
            'CREATION': 'Création',
            'MODIFICATION': 'Modification',
            'SUPPRESSION': 'Suppression',
            'CHANGEMENT_STATUT': 'Changement de statut',
            'VALIDATION': 'Validation',
            'RENVOI': 'Renvoi',
            'ENVOI_EMAIL': 'Envoi email',
            'CONNEXION': 'Connexion',
            'DECONNEXION': 'Déconnexion',
            'RESET_PASSWORD': 'Reset mot de passe',
            'CHANGEMENT_MOT_DE_PASSE': 'Changement mot de passe',
            'IMPORT': 'Import',
            'EXPORT': 'Export'
        };
        return labels[action] || action;
    }

    getActionClass(action: string): string {
        if (action.includes('CREATION'))    return 'badge-success';
        if (action.includes('MODIFICATION')) return 'badge-info';
        if (action.includes('SUPPRESSION'))  return 'badge-danger';
        if (action.includes('VALIDATION'))   return 'badge-warning';
        if (action.includes('EMAIL'))        return 'badge-email';
        if (action.includes('CONNEXION'))    return 'badge-connexion';
        return 'badge-neutral';
    }

    getEntiteLabel(entite: string): string {
        const labels: { [k: string]: string } = {
            'ACTIVITE': 'Activité',
            'AFFECTATION': 'Affectation',
            'AGENT': 'Agent',
            'UTILISATEUR': 'Utilisateur',
            'PROFIL': 'Profil',
            'CONFLIT': 'Conflit',
            'AUTHENTIFICATION': 'Authentification',
            'DOCUMENT': 'Document',
            'EMAIL': 'Email',
            'SYSTEME': 'Système'
        };
        return labels[entite] || entite;
    }

    getUserDisplay(log: AuditLog): string {
        return log.utilisateurNomComplet || log.utilisateurUsername || '(système)';
    }

    // ============================================================
    // Export CSV
    // ============================================================

    exportToCsv(): void {
        if (this.logs.length === 0) return;
        const columns = [
            { key: 'dateAction',          label: 'Date' },
            { key: 'utilisateurUsername', label: 'Utilisateur' },
            { key: 'utilisateurNomComplet', label: 'Nom complet' },
            { key: 'action',              label: 'Action' },
            { key: 'entite',              label: 'Entité' },
            { key: 'entiteLibelle',       label: 'Libellé' },
            { key: 'ip',                  label: 'IP' }
        ];
        const data = this.logs.map(l => ({
            ...l,
            dateAction: new Date(l.dateAction).toLocaleString('fr-FR'),
            action: this.getActionLabel(l.action),
            entite: this.getEntiteLabel(l.entite)
        }));
        this.exportService.exportToExcel(data, columns, 'audit_logs',
            'Audit', 'Journal d\'audit', `Export du ${new Date().toLocaleString('fr-FR')}`);
    }
}