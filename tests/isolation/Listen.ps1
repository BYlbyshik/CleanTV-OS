# Local test endpoint for the Android emulator. Read no data and keep no logs.
$ErrorActionPreference = 'Stop'
$listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 35671)
$listener.ExclusiveAddressUse = $true
$deadline = [DateTime]::UtcNow.AddHours(3)
try {
    $listener.Start(4)
    Write-Output 'Ready on 127.0.0.1:35671. Press Ctrl+C to stop.'
    while ([DateTime]::UtcNow -lt $deadline) {
        if (!$listener.Pending()) {
            Start-Sleep -Milliseconds 100
            continue
        }
        $peer = $listener.AcceptTcpClient()
        try {
            $peer.SendTimeout = 1000
            $peer.NoDelay = $true
            $peer.GetStream().WriteByte(1)
            # Let the emulator's network backend deliver the ACK before FIN.
            Start-Sleep -Milliseconds 500
        } catch [System.IO.IOException] {
            # The guest closed the connection.
        } finally {
            $peer.Dispose()
        }
    }
} finally {
    $listener.Stop()
}
