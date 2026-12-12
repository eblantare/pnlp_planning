import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';

export interface ArchiveDoc {
    id: string;
    typeDocument: 'TDR' | 'ORDRE_MISSION' | 'LETTRE_INVITATION';
    titreActivite: string;
    nomFichier: string;
    dateArchivage: string;
}

@Injectable({
    providedIn: 'root'
})
export class ArchiveService {
    private apiUrl = `${environment.apiUrl}/archives`;

    constructor(private http: HttpClient) {}

    getArchives(type?: string): Observable<ArchiveDoc[]> {
        let params = new HttpParams();
        if (type) params = params.set('type', type);
        return this.http.get<ArchiveDoc[]>(this.apiUrl, { params });
    }

    downloadArchive(id: string): Observable<Blob> {
        return this.http.get(`${this.apiUrl}/${id}/download`, {
            responseType: 'blob'
        });
    }
}