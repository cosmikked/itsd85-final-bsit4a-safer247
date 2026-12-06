import { GatewayStatusCard } from "@/features/rfgateway/GatewayStatusCard";
import { MicCard } from "@/features/rfgateway/MicCard";
import { WavTester } from "@/features/rfgateway/WavTester";

export default function RfGatewayPage() {
  return (
    <div className="flex max-w-3xl flex-col gap-4">
      <div>
        <h1 className="text-2xl font-bold tracking-tight">RF Gateway</h1>
        <p className="text-sm text-muted-foreground">Radio modem health and an audio test for the decode path.</p>
      </div>
      <GatewayStatusCard />
      <MicCard />
      <WavTester />
    </div>
  );
}
