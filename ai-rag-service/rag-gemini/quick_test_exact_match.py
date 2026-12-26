#!/usr/bin/env python3
"""
Quick test để kiểm tra exact matching
"""

import requests

BACKEND_URL = "http://localhost:8000"

def quick_test(query):
    print(f"\n{'='*80}")
    print(f"🧪 Query: {query}")
    print(f"{'='*80}")
    
    response = requests.post(
        f"{BACKEND_URL}/api/chat",
        json={
            "message": query,
            "conversation_history": [],
            "user_id": 1
        },
        timeout=30
    )
    
    if response.status_code == 200:
        data = response.json()
        
        doctors = data.get('recommended_doctors', [])
        services = data.get('recommended_services', [])
        
        print(f"\n📊 Results:")
        print(f"   👨‍⚕️ Doctors: {len(doctors)}")
        print(f"   🏥 Services: {len(services)}")
        
        if services:
            print(f"\n   🏥 Services recommended:")
            for svc in services:
                print(f"      ✅ {svc['service_name']}")
                print(f"         Type: {svc['service_type']}, Confidence: {svc['confidence']}")
        
        if doctors:
            print(f"\n   👨‍⚕️ Doctors recommended:")
            for doc in doctors:
                print(f"      ❌ {doc['doctor_name']} ({doc['specialty']})")
                print(f"         (KHÔNG NÊN GỢI Ý khi user hỏi về dịch vụ!)")
        
        # Validate
        if len(services) > 0 and len(doctors) == 0:
            print(f"\n   ✅ PASS - Chỉ gợi ý service, không gợi ý doctor")
        elif len(services) > 0 and len(doctors) > 0:
            print(f"\n   ❌ FAIL - Không nên gợi ý doctor khi hỏi về dịch vụ!")
        elif len(services) == 0:
            print(f"\n   ⚠️  WARNING - Không tìm thấy service nào!")
    else:
        print(f"❌ Error: {response.status_code}")

if __name__ == "__main__":
    # Test case chính
    quick_test("Tôi muốn đặt gói khám tiền hôn nhân")
    
    # Test thêm
    quick_test("Gói khám sức khỏe tổng quát")
    quick_test("Xét nghiệm máu")
