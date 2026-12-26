"""
Script để index TẤT CẢ PDF trong folder medical_documents/
Tự động chạy PageIndex cho mỗi file và copy output sang indexed_documents/
"""

import os
import subprocess
import shutil
from pathlib import Path

# Paths
MEDICAL_DOCS_DIR = Path("./medical_documents")
PAGEINDEX_DIR = Path("./PageIndex")
PAGEINDEX_RESULTS_DIR = PAGEINDEX_DIR / "results"
OUTPUT_DIR = Path("./indexed_documents")
RUN_SCRIPT = PAGEINDEX_DIR / "run_pageindex.py"

# PageIndex options
PAGEINDEX_OPTIONS = {
    "--if-add-node-summary": "yes",
    "--if-add-node-text": "yes",
    "--if-add-node-id": "yes",
}

def is_already_indexed(pdf_path: Path) -> bool:
    """Kiểm tra xem PDF đã được index chưa"""
    # Tên file JSON output
    json_name = f"{pdf_path.stem}_structure.json"
    
    # Check trong cả 2 folders
    pageindex_output = PAGEINDEX_RESULTS_DIR / json_name
    final_output = OUTPUT_DIR / json_name
    
    # Nếu đã có JSON và PDF không mới hơn JSON
    if final_output.exists():
        json_time = final_output.stat().st_mtime
        pdf_time = pdf_path.stat().st_mtime
        
        # Nếu PDF không mới hơn JSON → đã index rồi
        if pdf_time <= json_time:
            return True
    
    return False

def index_pdf(pdf_path: Path, force: bool = False):
    """Index một PDF file bằng PageIndex"""
    print(f"\n{'='*80}")
    print(f"📄 Processing: {pdf_path.name}")
    print(f"{'='*80}")
    
    # Check nếu đã index rồi
    if not force and is_already_indexed(pdf_path):
        print(f"⏭️  SKIP: Already indexed (use --force to re-index)")
        return "skipped"
    
    # Build command
    cmd = [
        "python",
        "run_pageindex.py",  # Chỉ cần tên file vì đã chạy từ trong PageIndex dir
        "--pdf_path", str(pdf_path.absolute())
    ]
    
    # Add options
    for key, value in PAGEINDEX_OPTIONS.items():
        cmd.extend([key, value])
    
    print(f"🔧 Command: {' '.join(cmd)}")
    
    try:
        # Chạy PageIndex - KHÔNG capture output để tránh encoding issues
        # PageIndex sẽ print progress trực tiếp ra console
        # JSON file sẽ được tạo đúng không bị ảnh hưởng
        result = subprocess.run(
            cmd,
            cwd=str(PAGEINDEX_DIR),
            # Không capture_output - để PageIndex print trực tiếp
        )
        
        # Check xem JSON file có được tạo không
        json_name = f"{pdf_path.stem}_structure.json"
        output_json = PAGEINDEX_RESULTS_DIR / json_name
        
        if result.returncode == 0 and output_json.exists():
            print(f"✅ Successfully indexed: {pdf_path.name}")
            return True
        else:
            print(f"❌ Error indexing {pdf_path.name} (returncode: {result.returncode})")
            print(f"   Expected output: {output_json}")
            print(f"   File exists: {output_json.exists()}")
            return False
            
    except Exception as e:
        print(f"❌ Exception: {e}")
        return False

def copy_results():
    """Copy JSON từ PageIndex/results/ sang indexed_documents/"""
    print(f"\n{'='*80}")
    print("📦 Copying results to indexed_documents/")
    print(f"{'='*80}")
    
    # Create output dir
    OUTPUT_DIR.mkdir(exist_ok=True)
    
    if not PAGEINDEX_RESULTS_DIR.exists():
        print(f"⚠️ Results directory not found: {PAGEINDEX_RESULTS_DIR}")
        return
    
    # Copy all JSON files
    copied = 0
    for json_file in PAGEINDEX_RESULTS_DIR.glob("*_structure.json"):
        dest = OUTPUT_DIR / json_file.name
        shutil.copy2(json_file, dest)
        print(f"✅ Copied: {json_file.name}")
        copied += 1
    
    print(f"\n📊 Total copied: {copied} files")

def main():
    """Main function"""
    import sys
    
    # Parse arguments
    force_reindex = "--force" in sys.argv or "-f" in sys.argv
    auto_yes = "--yes" in sys.argv or "-y" in sys.argv
    
    print("\n" + "="*80)
    print("🚀 BATCH PDF INDEXING WITH PAGEINDEX")
    print("="*80)
    
    if force_reindex:
        print("⚠️  FORCE MODE: Will re-index all PDFs")
    
    # Check directories
    if not MEDICAL_DOCS_DIR.exists():
        print(f"❌ Error: {MEDICAL_DOCS_DIR} not found!")
        print(f"   Please create it and add PDF files")
        return
    
    if not PAGEINDEX_DIR.exists():
        print(f"❌ Error: {PAGEINDEX_DIR} not found!")
        print(f"   Please clone PageIndex repository")
        return
    
    if not RUN_SCRIPT.exists():
        print(f"❌ Error: {RUN_SCRIPT} not found!")
        return
    
    # Find all PDFs
    pdf_files = list(MEDICAL_DOCS_DIR.glob("*.pdf"))
    
    if not pdf_files:
        print(f"⚠️ No PDF files found in {MEDICAL_DOCS_DIR}")
        print(f"   Please add some PDF files to index")
        return
    
    print(f"\n📚 Found {len(pdf_files)} PDF files:")
    
    # Check which ones need indexing
    need_index = []
    already_indexed = []
    
    for pdf in pdf_files:
        if force_reindex or not is_already_indexed(pdf):
            need_index.append(pdf)
            print(f"   🆕 {pdf.name}")
        else:
            already_indexed.append(pdf)
            print(f"   ✅ {pdf.name} (already indexed)")
    
    if not need_index:
        print(f"\n✅ All PDFs are already indexed!")
        print(f"   Use --force to re-index all")
        return
    
    # Confirm
    print(f"\n📊 Summary:")
    print(f"   - Need to index: {len(need_index)} PDFs")
    print(f"   - Already indexed: {len(already_indexed)} PDFs")
    
    if not auto_yes:
        print(f"\n⚠️  This will index {len(need_index)} PDFs (may take a while)")
        response = input("Continue? (y/n): ").lower()
        
        if response != 'y':
            print("❌ Cancelled")
            return
    
    # Index each PDF
    print(f"\n{'='*80}")
    print("🔄 Starting batch indexing...")
    print(f"{'='*80}")
    
    success_count = 0
    failed_count = 0
    skipped_count = 0
    
    for i, pdf_path in enumerate(need_index, 1):
        print(f"\n[{i}/{len(need_index)}]")
        
        result = index_pdf(pdf_path, force=force_reindex)
        
        if result == True:
            success_count += 1
        elif result == "skipped":
            skipped_count += 1
        else:
            failed_count += 1
    
    # Copy results
    copy_results()
    
    # Summary
    print(f"\n{'='*80}")
    print("📊 BATCH INDEXING SUMMARY")
    print(f"{'='*80}")
    print(f"✅ Success: {success_count}")
    print(f"⏭️  Skipped: {len(already_indexed)} (already indexed)")
    print(f"❌ Failed: {failed_count}")
    print(f"📁 Output directory: {OUTPUT_DIR.absolute()}")
    print(f"{'='*80}\n")
    
    if success_count > 0:
        print("✅ Done! You can now start the backend server:")
        print("   python backend_server_v2.py")
    
    print("\n💡 Tips:")
    print("   - Use --force or -f to re-index all PDFs")
    print("   - Use --yes or -y to skip confirmation")

if __name__ == "__main__":
    main()
