import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';

export interface PtaDocument {
    id: string;
    numeroOrdre: number;
    titre: string;
    nomFichier: string;
    typeFichier: string;
    tailleOctets?: number;
    dateAjout: string;
    dateDocument?: string;
}

@Injectable({ providedIn: 'root' })
export class PtaService {
    private apiUrl = `${environment.apiUrl}/pta`;

    constructor(private http: HttpClient) {}

    getDocuments(debut?: string, fin?: string): Observable<PtaDocument[]> {
        let params = new HttpParams();
        if (debut) params = params.set('debut', debut);
        if (fin) params = params.set('fin', fin);
        return this.http.get<PtaDocument[]>(this.apiUrl, { params });
    }

    importer(file: File, titre: string, dateDocument?: string): Observable<PtaDocument> {
        const formData = new FormData();
        formData.append('file', file);
        formData.append('titre', titre);
        if (dateDocument) formData.append('dateDocument', dateDocument);
        return this.http.post<PtaDocument>(`${this.apiUrl}/import`, formData);
    }

    telecharger(id: string): Observable<Blob> {
        return this.http.get(`${this.apiUrl}/${id}/download`, { responseType: 'blob' });
    }

    supprimer(id: string): Observable<void> {
        return this.http.delete<void>(`${this.apiUrl}/${id}`);
    }
}