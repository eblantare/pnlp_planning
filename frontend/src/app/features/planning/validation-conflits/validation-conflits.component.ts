import { Component, OnInit, ViewEncapsulation } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import {
    PlanningService,
    Activite,
    ConflitAgent,
    ValidationConflit,
    DecisionValidation
} from '../../../core/services/planning.service';
import { AgentService, Agent } from '../../../core/services/agent.service';
import { PermissionService } from '../../../core/services/permission.service';
import { RefreshService } from '../../../core/services/refresh.service';

interface ConflitEditable {
    affectationId: string;
    agentId: string;
    agentNom: string;
    agentPrenom: string;
    agentPoste?: string;
    typeConflit: string;
    activiteConflit?: string;
    dateDebut?: string;
    dateFin?: string;
    motif?: string;

    action: 'EN_ATTENTE' | 'RETIRER' | 'REMPLACER' | 'FORCER';
    agentRemplacantId?: string;
    agentRemplacantNom?: string;

    motifResolution: string;
}

@Component({
    selector: 'app-validation-conflits',
    standalone: true,
    imports: [CommonModule, FormsModule],
    templateUrl: './validation-conflits.component.html',
    styleUrls: ['./validation-conflits.component.css'],
    encapsulation: ViewEncapsulation.None
})
export class ValidationConflitsComponent implements OnInit {

    activites: Activite[] = [];
    isLoading = false;
    errorMessage = '';
    successMessage = '';

    showModal = false;
    activiteSelectionnee: Activite | null = null;
    conflitsEditable: ConflitEditable[] = [];
    commentaire = '';
    decisionEnCours: 'VALIDER' | 'RENVOYER_NIVEAU_SUPERIEUR' | 'RENVOYER_PLANIFICATEUR' | null = null;

    remplacantsDisponibles: Agent[] = [];
    isLoadingRemplacants = false;
    indexRemplacantEnCours: number | null = null;

    niveauValidation: number | null = null;

    constructor(
        private planningService: PlanningService,
        private agentService: AgentService,
        public permissionService: PermissionService,
        private refreshService: RefreshService
    ) { }

    ngOnInit(): void {
        this.niveauValidation = this.permissionService.getNiveauValidation();
        this.loadActivitesAValider();
    }

    loadActivitesAValider(): void {
        this.isLoading = true;
        this.planningService.getActivitesAValider().subscribe({
            next: (data) => {
                this.activites = data || [];
                this.isLoading = false;
            },
            error: (err) => {
                console.error('Erreur chargement activités à valider', err);
                this.showError('Impossible de charger les activités à valider');
                this.isLoading = false;
            }
        });
    }

    ouvrirTraitement(activite: Activite): void {
        this.activiteSelectionnee = activite;
        this.commentaire = '';
        this.decisionEnCours = null;

        this.conflitsEditable = (activite.conflits || []).map(c => ({
            affectationId: c.affectationId!,
            agentId: c.agentId,
            agentNom: c.agentNom,
            agentPrenom: c.agentPrenom,
            agentPoste: c.agentPoste,
            typeConflit: c.typeConflit,
            activiteConflit: c.activiteConflit,
            dateDebut: c.dateDebut,
            dateFin: c.dateFin,
            motif: c.motif,
            action: (c.actionValidation as any) || 'EN_ATTENTE',
            agentRemplacantId: c.agentRemplacantId,
            agentRemplacantNom: c.agentRemplacantNom,
            motifResolution: c.motifConflit || ''
        }));

        this.showModal = true;
    }

    fermerModal(): void {
        this.showModal = false;
        this.activiteSelectionnee = null;
        this.conflitsEditable = [];
        this.commentaire = '';
        this.decisionEnCours = null;
        this.indexRemplacantEnCours = null;
        this.remplacantsDisponibles = [];
    }

    setAction(index: number, action: 'RETIRER' | 'REMPLACER' | 'FORCER'): void {
        const c = this.conflitsEditable[index];
        if (!c) return;

        c.action = action;

        if (action !== 'REMPLACER') {
            c.agentRemplacantId = undefined;
            c.agentRemplacantNom = undefined;
        }

        if (action === 'REMPLACER') {
            this.ouvrirSelectionRemplacant(index);
        }

        if ((action === 'RETIRER' || action === 'FORCER') && this.commentaire) {
            c.motifResolution = this.commentaire;
        }
    }

    ouvrirSelectionRemplacant(index: number): void {
        const c = this.conflitsEditable[index];
        if (!c) return;

        this.indexRemplacantEnCours = index;
        this.isLoadingRemplacants = true;
        this.remplacantsDisponibles = [];

        const debut = this.activiteSelectionnee?.dateDebut || '';
        const fin = this.activiteSelectionnee?.dateFin || '';

        this.planningService.trouverRemplacants(debut, fin).subscribe({
            next: (agents) => {
                const idsDejaPresents = new Set(this.conflitsEditable.map(x => x.agentId));
                this.remplacantsDisponibles = agents.filter(a =>
                    a.id && !idsDejaPresents.has(a.id)
                );
                this.isLoadingRemplacants = false;
            },
            error: (err) => {
                console.error('Erreur chargement remplaçants', err);
                this.isLoadingRemplacants = false;
            }
        });
    }

    choisirRemplacant(agent: Agent): void {
        if (this.indexRemplacantEnCours === null) return;
        const c = this.conflitsEditable[this.indexRemplacantEnCours];
        if (!c || !agent.id) return;

        c.agentRemplacantId = agent.id;
        c.agentRemplacantNom = `${agent.prenom} ${agent.nom}`;
        c.action = 'REMPLACER';
        this.indexRemplacantEnCours = null;
        this.remplacantsDisponibles = [];
    }

    annulerSelectionRemplacant(): void {
        this.indexRemplacantEnCours = null;
        this.remplacantsDisponibles = [];
    }

    motifRequis(action: string): boolean {
        return action === 'RETIRER' || action === 'FORCER';
    }

    tousConflitsTraites(): boolean {
        if (this.conflitsEditable.length === 0) return true;

        for (const c of this.conflitsEditable) {
            if (c.action === 'EN_ATTENTE') return false;
            if (c.action === 'REMPLACER' && !c.agentRemplacantId) return false;
            if (this.motifRequis(c.action)) {
                const motifEffectif = c.motifResolution || this.commentaire;
                if (!motifEffectif || motifEffectif.trim() === '') {
                    return false;
                }
            }
        }
        return true;
    }

    getNbConflitsRestants(): number {
        let count = 0;
        for (const c of this.conflitsEditable) {
            if (c.action === 'EN_ATTENTE') {
                count++;
            } else if (c.action === 'REMPLACER' && !c.agentRemplacantId) {
                count++;
            } else if (this.motifRequis(c.action)) {
                const motifEffectif = c.motifResolution || this.commentaire;
                if (!motifEffectif || motifEffectif.trim() === '') {
                    count++;
                }
            }
        }
        return count;
    }

    private buildActions(): ValidationConflit[] {
        return this.conflitsEditable.map(c => {
            const action: ValidationConflit = {
                affectationId: c.affectationId,
                action: c.action as any,
                agentRemplacantId: c.agentRemplacantId
            };

            const motifFinal = c.motifResolution || this.commentaire;
            if (motifFinal && motifFinal.trim() !== '') {
                action.motif = motifFinal.trim();
            }

            return action;
        });
    }

    enregistrerConflits(): void {
        if (!this.activiteSelectionnee?.id) return;

        if (!this.tousConflitsTraites()) {
            this.showError('Tous les conflits doivent être traités (avec motif pour RETIRER/FORCER)');
            return;
        }

        this.isLoading = true;
        this.planningService.traiterConflits(this.activiteSelectionnee.id, this.buildActions()).subscribe({
            next: (updated) => {
                this.showSuccess('Conflits enregistrés');
                this.activiteSelectionnee = updated;

                this.conflitsEditable = (updated.conflits || []).map(c => ({
                    affectationId: c.affectationId!,
                    agentId: c.agentId,
                    agentNom: c.agentNom,
                    agentPrenom: c.agentPrenom,
                    agentPoste: c.agentPoste,
                    typeConflit: c.typeConflit,
                    activiteConflit: c.activiteConflit,
                    dateDebut: c.dateDebut,
                    dateFin: c.dateFin,
                    motif: c.motif,
                    action: (c.actionValidation as any) || 'EN_ATTENTE',
                    agentRemplacantId: c.agentRemplacantId,
                    agentRemplacantNom: c.agentRemplacantNom,
                    motifResolution: c.motifConflit || ''
                }));

                this.isLoading = false;
                this.loadActivitesAValider();
            },
            error: (err) => {
                this.showError(err.error?.message || 'Erreur lors de l\'enregistrement');
                this.isLoading = false;
            }
        });
    }

    valider(): void {
        if (!this.activiteSelectionnee?.id) return;

        if (!this.peutAfficherBoutonValider()) {
            this.showError('Seul le validateur de niveau 3 peut valider définitivement cette activité.');
            return;
        }

        if (!this.commentaire || this.commentaire.trim() === '') {
            this.showError('Veuillez saisir un motif général de validation (dans le champ en bas).');
            return;
        }

        this.conflitsEditable.forEach(c => {
            if (c.action === 'RETIRER' || c.action === 'FORCER') {
                c.motifResolution = this.commentaire;
            }
        });

        if (!this.tousConflitsTraites()) {
            this.showError('Veuillez traiter tous les conflits avant de valider (motif obligatoire pour RETIRER/FORCER)');
            return;
        }

        const decision: DecisionValidation = {
            actions: this.buildActions(),
            decision: 'VALIDER',
            commentaire: this.commentaire
        };

        this.isLoading = true;
        this.planningService.valider(this.activiteSelectionnee.id, decision).subscribe({
            next: () => {
                this.showSuccess('Activité validée et publiée (visible par tous)');
                this.fermerModal();
                this.loadActivitesAValider();
                this.refreshService.demanderRafraichissement();
                this.isLoading = false;
            },
            error: (err) => {
                this.showError(err.error?.message || 'Erreur lors de la validation');
                this.isLoading = false;
            }
        });
    }

    renvoyerNiveauSuperieur(): void {
        if (!this.activiteSelectionnee?.id) return;

        if (!this.tousConflitsTraites()) {
            this.showError('Veuillez traiter tous les conflits avant de renvoyer');
            return;
        }

        if (!this.commentaire || this.commentaire.trim().length === 0) {
            this.showError('Un motif est obligatoire pour renvoyer au niveau supérieur');
            return;
        }

        if (!confirm('Renvoyer cette activité au niveau supérieur ?')) return;

        const decision: DecisionValidation = {
            actions: this.buildActions(),
            decision: 'RENVOYER_NIVEAU_SUPERIEUR',
            commentaire: this.commentaire
        };

        this.isLoading = true;
        this.planningService.valider(this.activiteSelectionnee.id, decision).subscribe({
            next: () => {
                this.showSuccess('Activité renvoyée au niveau supérieur');
                this.fermerModal();
                this.loadActivitesAValider();
                this.refreshService.demanderRafraichissement();
                this.isLoading = false;
            },
            error: (err) => {
                this.showError(err.error?.message || 'Erreur lors du renvoi');
                this.isLoading = false;
            }
        });
    }

    renvoyerPlanificateur(): void {
        if (!this.activiteSelectionnee?.id) return;

        if (!this.commentaire || this.commentaire.trim().length === 0) {
            this.showError('Un commentaire est obligatoire pour renvoyer au planificateur');
            return;
        }

        if (!confirm('Renvoyer cette activité au planificateur pour correction ?')) return;

        const decision: DecisionValidation = {
            actions: this.buildActions(),
            decision: 'RENVOYER_PLANIFICATEUR',
            commentaire: this.commentaire
        };

        this.isLoading = true;
        this.planningService.valider(this.activiteSelectionnee.id, decision).subscribe({
            next: () => {
                this.showSuccess('Activité renvoyée au planificateur');
                this.fermerModal();
                this.loadActivitesAValider();
                this.refreshService.demanderRafraichissement();
                this.isLoading = false;
            },
            error: (err) => {
                this.showError(err.error?.message || 'Erreur lors du renvoi');
                this.isLoading = false;
            }
        });
    }

    getNiveauLabel(): string {
        const n = this.niveauValidation;
        if (n === -1) return 'Super Admin (override)';
        if (n === 1 || n === 2 || n === 3) return `Validateur Niveau ${n}`;
        return 'Validateur';
    }

    getStatutLabel(statut?: string): string {
        const labels: { [key: string]: string } = {
            'EN_ATTENTE_VALIDATION': 'En attente de validation',
            'RENVOYE_POUR_CORRECTION': 'Renvoyé pour correction',
            'PLANIFIEE': 'Planifiée',
            'BROUILLON': 'Brouillon',
            'EN_COURS': 'En cours',
            'TERMINEE': 'Terminée',
            'ANNULEE': 'Annulée',
            'REPORTEE': 'Reportée'
        };
        return labels[statut || ''] || statut || '-';
    }

    showSuccess(message: string): void {
        this.successMessage = message;
        setTimeout(() => this.successMessage = '', 4000);
    }

    showError(message: string): void {
        this.errorMessage = message;
        setTimeout(() => this.errorMessage = '', 5000);
    }

    // ✅ NOUVEAU : Condition stricte pour l'affichage du bouton
    peutAfficherBoutonValider(): boolean {
        return this.niveauValidation === 3 || this.niveauValidation === -1;
    }

    getBoutonValiderLabel(): string {
        const n = this.niveauValidation;
        if (n === -1) return 'Valider';
        if (n === 3) return 'Valider l\'activité';
        return 'Valider';
    }

    peutRenvoyerNiveauSuperieur(): boolean {
        return this.niveauValidation !== null
            && this.niveauValidation !== 3
            && this.niveauValidation !== -1;
    }
}