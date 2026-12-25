<?php
// Arif SMS Radar receiver. Upload to any PHP hosting with https.
$KEY = 'CHANGE_THIS';   // put a long random key here, and the same one in the app
$FILE = __DIR__ . '/sms_data.php';   // first line stops anyone reading it from a browser

header('Content-Type: application/json');
function out($code, $data) { http_response_code($code); echo json_encode($data); exit; }

if ($KEY === 'CHANGE_THIS') out(500, ['ok' => false, 'message' => 'Set the key in sms.php']);
$in = json_decode(file_get_contents('php://input'), true);
$given = $_SERVER['REQUEST_METHOD'] === 'POST' ? ($in['readerKey'] ?? '') : ($_GET['key'] ?? '');
if (!is_string($given) || !hash_equals($KEY, $given)) out(403, ['ok' => false, 'message' => 'Wrong key']);
if ($_SERVER['REQUEST_METHOD'] !== 'POST') out(200, ['ok' => true, 'autoApprove' => false]);

$sender = substr((string)($in['sender'] ?? ''), 0, 40);
$body = substr((string)($in['body'] ?? ''), 0, 1000);
if ($sender === '' || $body === '') out(400, ['ok' => false, 'message' => 'Empty SMS']);
preg_match('/(?:TrxID|TxnID|TxnId|Txn ID)\s*[:\-]?\s*([A-Z0-9]{6,})/i', $body, $m);
$trx = strtoupper($m[1] ?? md5($sender . $body));

$f = fopen($FILE, 'c+');
if (!$f || !flock($f, LOCK_EX)) out(500, ['ok' => false, 'message' => 'Cannot write data file']);
if (fstat($f)['size'] === 0) fwrite($f, "<?php exit; ?>\n");
rewind($f);
while (($line = fgets($f)) !== false) {
    $old = json_decode($line, true);
    if (($old['trx'] ?? null) === $trx) out(200, ['ok' => true, 'approved' => false]);   // already saved
}
fseek($f, 0, SEEK_END);
$saved = fwrite($f, json_encode(['trx' => $trx, 'sender' => $sender, 'body' => $body, 'time' => time()]) . "\n");
fclose($f);
if (!$saved) out(500, ['ok' => false, 'message' => 'Save failed']);
out(200, ['ok' => true, 'approved' => false]);
