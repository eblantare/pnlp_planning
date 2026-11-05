import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ArchivesLettreComponent } from './archives-lettre.component';

describe('ArchivesLettreComponent', () => {
  let component: ArchivesLettreComponent;
  let fixture: ComponentFixture<ArchivesLettreComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ArchivesLettreComponent]
    })
    .compileComponents();
    
    fixture = TestBed.createComponent(ArchivesLettreComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });
});
