"""Build with python docs/submission/brief.py on Windows with ReportLab and Pillow."""
from pathlib import Path

from PIL import Image
from reportlab.lib.pagesizes import A4
from reportlab.lib.utils import ImageReader, simpleSplit
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.pdfgen.canvas import Canvas

here = Path(__file__).resolve().parent
for face, file in [('Body', 'segoeui'), ('Bold', 'segoeuib'), ('Book', 'georgia')]:
    pdfmetrics.registerFont(TTFont(face, f'C:/Windows/Fonts/{file}.ttf'))
doc = Canvas(str(here / 'RELAY.pdf'), pagesize=A4, invariant=1)
doc.setTitle('RELAY | Offline payments and recovery')
doc.setAuthor('Offline-CBDC')
W, H = A4
green, ink, rose, pale = '#104C46', '#243D3C', '#963955', '#E7F3ED'
left, right = 44, W - 44


def text(x, y, value, font='Body', size=11, color=ink, align_right=False):
    doc.setFillColor(color)
    doc.setFont(font, size)
    width = pdfmetrics.stringWidth(value, font, size)
    assert 0 <= (x - width if align_right else x) and (x if align_right else x + width) <= W
    (doc.drawRightString if align_right else doc.drawString)(x, H - y, value)


def para(y, value, x=left, width=W-88, size=11, leading=17):
    for line in simpleSplit(value, 'Body', size, width):
        text(x, y, line, size=size)
        y += leading
    return y


def rule(y):
    doc.setStrokeColor('#B9CFC4')
    doc.setLineWidth(.6)
    doc.line(left, H - y, right, H - y)


def page(number, label):
    text(left, 42, 'RELAY    /    OFFLINE-CBDC', 'Bold', 10, green)
    text(right, 42, label.upper(), 'Bold', 9, rose, True)
    rule(56)
    rule(788)
    text(left, 809, 'LOCAL SIMULATION     /     SYNTHETIC INR', 'Bold', 8, green)
    text(right, 809, f'PROJECT BRIEF     /     0{number}', 'Bold', 8, green, True)


def item(y, n, title, detail):
    text(left, y, n, 'Book', 16, rose)
    text(95, y, title, 'Bold', 13, green)
    assert para(y + 21, detail, 95, right - 95) <= y + 78


def band(y, lines):
    doc.setFillColor(pale)
    doc.rect(left, H - y - 76, right - left, 76, stroke=0, fill=1)
    for i, (value, label) in enumerate(lines):
        x = left + 16 + i * 165
        text(x, y + 34, value, 'Book', 19, green)
        text(x, y + 56, label, 'Bold', 9)


page(1, 'The problem')
text(left, 115, 'When the receipt goes missing', 'Book', 29, green)
para(150, 'Two people are offline. The seller accepts a payment, then the connection drops. '
     'How can the buyer recover the result without paying twice?', size=13, leading=19)
doc.drawImage(ImageReader(Image.open(here.parents[1] / 'website/public/spring.webp')),
              left, H - 211 - (W-88)/2, W-88, (W-88)/2)
text(left, 500, 'One purchase keeps one identity', 'Book', 20, green)
para(527, 'RELAY keeps the purchase ID and signed evidence on the phone. A QR scan can resume '
     'a Bluetooth exchange. Either participant can reconnect to the issuer for reconciliation. '
     'The receiver sees a pending payment until the issuer records the transfer.')
band(595, [('2', 'Android emulators'), ('INR 461.00', 'Total settled'), ('2', 'Matching journals')])
para(708, 'The experiment uses a local Spring Boot service, PostgreSQL and Kotlin wallets. '
     'It tests how the system recovers from faults using simulated balances. Physical radio '
     'quality and real bank settlement remain outside the result.')
doc.showPage()

page(2, 'Payment lifecycle')
text(left, 110, 'Follow the money', 'Book', 29, green)
para(142, 'Both accounts begin with INR 5,000. The sender moves INR 750 into the offline wallet '
     'and reserves two single-use amounts before going offline.')
item(219, '01', 'Check the recipient offline',
     'The receiver signs a request. The sender checks the entered mobile number against '
     'a short-lived credential issued while online. The number alone cannot authorize payment.')
item(312, '02', 'Save the signed payment before sending',
     'After the user approves, the wallet records the payment and consumes its local grant. '
     'The first request, payment and receipt travel over paired Bluetooth Classic.')
item(405, '03', 'Recover the purchase after a lost receipt',
     'The second exchange uses QR. The receiver reconnects first. The sender recovers '
     'the original outcome from the issuer using the saved purchase ID.')
rule(485)
for i, row in enumerate([
    ('Simulated INR', 'Reserved', 'Paid', 'Returned'),
    ('Bluetooth Classic', '250.00', '150.75', '99.25'),
    ('QR with receipt loss', '500.00', '310.25', '189.75'),
    ('Total', '750.00', '461.00', '289.00'),
]):
    for j, value in enumerate(row):
        text([left, 316, 430, right][j], 508 + i*31, value,
             'Bold' if i in (0, 3) else 'Body', 11, green if i in (0, 3) else ink, j > 0)
    rule(518 + i*31)
band(642, [('4,539.00', 'Sender'), ('5,461.00', 'Receiver'), ('10,000.00', 'Combined balance')])
para(751, 'The issuer returns unused value to the sender when it posts each journal.')
doc.showPage()

page(3, 'Demonstration')
text(left, 110, 'Reproduce the result', 'Book', 29, green)
para(142, 'Use two fresh PowerShell windows at the repository root on the prepared Windows lab. '
     'Setup instructions and the presentation script are in docs/submission/README.md.')
for y, label, cmd in [(209, '01   Start the issuer and wait for both local ports', './scripts/defend.ps1 -Serve'),
                      (293, '02   Run the checks in the second window', './scripts/defend.ps1 -Emulators')]:
    text(left, y, label, 'Bold', 12, green)
    text(left, y+27, cmd, 'Courier', 12, rose)
    rule(y+45)
text(left, 384, 'What to look for', 'Book', 20, green)
item(428, 'A', 'Authorization',
     'The app refuses the wrong mobile number and a one-paisa change. Cancelling approval '
     'preserves both grants. The local enrollment inbox simulates a code delivery channel.')
item(518, 'B', 'Recovery and accounting',
     'Two purchases produce two matching journals. A separate replay test with 12 workers '
     'retries three transfers 1,000 times in total. No extra debit posts. The ledger audit '
     'also checks prior activity, so its journal count increases across runs.')
item(614, 'C', 'Limits of the evidence',
     'A compromised wallet could present conflicting claims offline. The issuer resolves '
     'competing claims at settlement. Physical devices and independent testing are still needed.')
rule(693)
text(left, 719, 'Separate Bluetooth LE result', 'Bold', 11, rose)
para(742, 'The emulator rejected the required link authentication. QR recovered the payment. '
     'The strict LE test failed and remains separate from the standard demonstration.')
doc.showPage()
doc.save()
