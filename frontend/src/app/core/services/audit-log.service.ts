import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';

export interface AuditLog {
    id: number;
    utilisateurId?: string;
    utilisateurUsername?: string;
    utilisateurNomComplet?: string;
    action: string;
    entite: string;
    entiteId?: string;
    entiteLibelle?: string;
    details?: any;
    ip?: string;
    userAgent?: string;
    dateAction: string;
}

export interface AuditSearchResult {
    content: AuditLog[];
    totalElements: number;
    totalPages: number;
    currentPage: number;
    pageSize: number;
}

export interface AuditFilters {
    utilisateurId?: string;
    action?: string;
    entite?: string;
    dateDebut?: string;
    dateFin?: string;
    search?: string;
    page?: number;
    size?: number;
}

@Injectable({
    providedIn: 'root'
})
export class AuditLogService {
    private apiUrl = `${environment.apiUrl}/audit-logs`;

    constructor(private http: HttpClient) { }

    search(filters: AuditFilters): Observable<AuditSearchResult> {
        let params = new HttpParams();
        if (filters.utilisateurId) params = params.set('utilisateurId', filters.utilisateurId);
        if (filters.action)        params = params.set('action', filters.action);
        if (filters.entite)        params = params.set('entite', filters.entite);
        if (filters.dateDebut)     params = params.set('dateDebut', filters.dateDebut);
        if (filters.dateFin)       params = params.set('dateFin', filters.dateFin);
        if (filters.search)        params = params.set('search', filters.search);
        if (filters.page !== undefined) params = params.set('page', String(filters.page));
        if (filters.size !== undefined) params = params.set('size', String(filters.size));

        return this.http.get<AuditSearchResult>(this.apiUrl, { params });
    }

    getById(id: number): Observable<AuditLog> {
        return this.http.get<AuditLog>(`${this.apiUrl}/${id}`);
    }

    getActions(): Observable<string[]> {
        return this.http.get<string[]>(`${this.apiUrl}/actions`);
    }

    getEntites(): Observable<string[]> {
        return this.http.get<string[]>(`${this.apiUrl}/entites`);
    }
}