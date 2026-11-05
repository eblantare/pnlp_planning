import { ComponentFixture, TestBed } from '@angular/core/testing';

import { ArchivesTdrComponent } from './archives-tdr.component';

describe('ArchivesTdrComponent', () => {
  let component: ArchivesTdrComponent;
  let fixture: ComponentFixture<ArchivesTdrComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ArchivesTdrComponent]
    })
    .compileComponents();
    
    fixture = TestBed.createComponent(ArchivesTdrComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });
});
