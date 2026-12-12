import { Routes } from '@angular/router';
import { authGuard, roleGuard } from './core/guards/auth.guard';
import { permissionGuard } from './core/guards/permission.guard';

export const routes: Routes = [
    // ============================================================
    // ROUTES PUBLIQUES
    // ============================================================
    {
        path: 'login',
        loadComponent: () => import('./features/auth/login/login.component')
            .then(m => m.LoginComponent)
    },
    // ✅ RESTAURÉ : Mot de passe oublié
    {
        path: 'forgot-password',
        loadComponent: () => import('./features/auth/forgot-password/forgot-password.component')
            .then(m => m.ForgotPasswordComponent)
    },
    // ✅ RESTAURÉ : Réinitialisation avec token
    {
        path: 'reset-password',
        loadComponent: () => import('./features/auth/reset-password/reset-password.component')
            .then(m => m.ResetPasswordComponent)
    },

    // ============================================================
    // ROUTES PROTÉGÉES
    // ============================================================
    {
        path: 'dashboard',
        canActivate: [authGuard, permissionGuard],
        data: { menu: 'DASHBOARD' },
        loadComponent: () => import('./features/dashboard/dashboard.component')
            .then(m => m.DashboardComponent)
    },
    // ✅ IMPORTANT : routes planning/validation AVANT planning
    {
        path: 'planning/validation',
        canActivate: [authGuard, permissionGuard],
        data: { menu: 'VALIDATION' },
        loadComponent: () => import('./features/planning/validation-conflits/validation-conflits.component')
            .then(m => m.ValidationConflitsComponent)
    },
    {
        path: 'planning',
        canActivate: [authGuard, permissionGuard],
        data: { menu: 'PLANNING' },
        loadComponent: () => import('./features/planning/planning.component')
            .then(m => m.PlanningComponent)
    },
    {
        path: 'statistiques',
        canActivate: [authGuard, permissionGuard],
        data: { menu: 'STATISTIQUES' },
        loadComponent: () => import('./features/statistiques/statistiques.component')
            .then(m => m.StatistiquesComponent)
    },
    {
        path: 'agents',
        canActivate: [authGuard, permissionGuard],
        data: { menu: 'AGENTS' },
        loadComponent: () => import('./features/agents/agents.component')
            .then(m => m.AgentsComponent)
    },
    {
        path: 'utilisateurs',
        canActivate: [authGuard, permissionGuard],
        data: { menu: 'UTILISATEURS' },
        loadComponent: () => import('./features/utilisateurs/utilisateurs.component')
            .then(m => m.UtilisateursComponent)
    },
    {
        path: 'profils',
        canActivate: [authGuard, permissionGuard],
        data: { menu: 'PROFILS' },
        loadComponent: () => import('./features/profils/profils.component')
            .then(m => m.ProfilsComponent)
    },
    // ✅ NOUVEAU : ARCHIVES (Accessibles à ceux qui ont accès au Planning)
    {
        path: 'archives/tdr',
        canActivate: [authGuard, permissionGuard],
        data: { menu: 'PLANNING' }, // ✅ Modifié
        loadComponent: () => import('./features/archives/archives-tdr/archives-tdr.component')
            .then(m => m.ArchivesTdrComponent)
    },
    {
        path: 'archives/ordres-mission',
        canActivate: [authGuard, permissionGuard],
        data: { menu: 'PLANNING' }, // ✅ Modifié
        loadComponent: () => import('./features/archives/archives-om/archives-om.component')
            .then(m => m.ArchivesOmComponent)
    },
    {
        path: 'archives/lettres-invitation',
        canActivate: [authGuard, permissionGuard],
        data: { menu: 'PLANNING' }, // ✅ Modifié
        loadComponent: () => import('./features/archives/archives-lettre/archives-lettre.component')
            .then(m => m.ArchivesLettreComponent)
    },

    // ============================================================
    // ACCÈS REFUSÉ
    // ============================================================
    {
        path: 'acces-refuse',
        canActivate: [authGuard],
        loadComponent: () => import('./features/acces-refuse/acces-refuse.component')
            .then(m => m.AccesRefuseComponent)
    },
    {
        path: 'archives/pta',
        canActivate: [authGuard, permissionGuard],
        data: { menu: 'PLANNING' },
        loadComponent: () => import('./features/archives/archives-pta/archives-pta.component')
            .then(m => m.ArchivesPtaComponent)
    },
    // ✅ NOUVEAU : Journal d'audit
    {
        path: 'audit-logs',
        canActivate: [authGuard, permissionGuard],
        data: { menu: 'AUDIT' },
        loadComponent: () => import('./features/audit-logs/audit-logs.component')
            .then(m => m.AuditLogsComponent)
    },

    // ============================================================
    // REDIRECTIONS
    // ============================================================
    { path: '', redirectTo: 'login', pathMatch: 'full' },
    { path: '**', redirectTo: 'login' },

];