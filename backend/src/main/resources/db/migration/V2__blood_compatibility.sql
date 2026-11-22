CREATE TABLE blood_compatibility (
    donor_group VARCHAR(3) NOT NULL,
    recipient_group VARCHAR(3) NOT NULL,
    CONSTRAINT pk_blood_compatibility PRIMARY KEY (donor_group, recipient_group),
    CONSTRAINT chk_blood_compatibility_donor_group CHECK (
        donor_group IN ('A+', 'A-', 'B+', 'B-', 'AB+', 'AB-', 'O+', 'O-')
    ),
    CONSTRAINT chk_blood_compatibility_recipient_group CHECK (
        recipient_group IN ('A+', 'A-', 'B+', 'B-', 'AB+', 'AB-', 'O+', 'O-')
    )
);

INSERT INTO blood_compatibility (donor_group, recipient_group) VALUES
    ('O-', 'O-'),
    ('O-', 'O+'),
    ('O-', 'A-'),
    ('O-', 'A+'),
    ('O-', 'B-'),
    ('O-', 'B+'),
    ('O-', 'AB-'),
    ('O-', 'AB+'),
    ('O+', 'O+'),
    ('O+', 'A+'),
    ('O+', 'B+'),
    ('O+', 'AB+'),
    ('A-', 'A-'),
    ('A-', 'A+'),
    ('A-', 'AB-'),
    ('A-', 'AB+'),
    ('A+', 'A+'),
    ('A+', 'AB+'),
    ('B-', 'B-'),
    ('B-', 'B+'),
    ('B-', 'AB-'),
    ('B-', 'AB+'),
    ('B+', 'B+'),
    ('B+', 'AB+'),
    ('AB-', 'AB-'),
    ('AB-', 'AB+'),
    ('AB+', 'AB+');
