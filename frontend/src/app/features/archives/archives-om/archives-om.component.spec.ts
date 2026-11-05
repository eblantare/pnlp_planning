import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ArchivesOmComponent } from './archives-om.component';

describe('ArchivesOmComponent', () => {
  let component: ArchivesOmComponent;
  let fixture: ComponentFixture<ArchivesOmComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ArchivesOmComponent]
    })
    .compileComponents();
    
    fixture = TestBed.createComponent(ArchivesOmComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });
});
